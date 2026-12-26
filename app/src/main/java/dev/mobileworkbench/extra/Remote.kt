package dev.mobileworkbench.extra

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val ALIAS = "MobileWorkbench.Mcp.Headers.v1"
private const val LIMIT = 256L * 1024
private object Secrets {
    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val found = store.getKey(ALIAS, null)
        if (found is SecretKey) return found
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun seal(binding: String, token: String): String {
        if (token.isBlank()) return ""
        require(token.matches(Regex("""[a-zA-Z0-9_.~+/=-]{1,3072}""")))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(binding.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP)
    }

    fun open(binding: String, value: String): String {
        if (value.isEmpty()) return ""
        val encoded = Base64.decode(value, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, encoded, 0, 12))
        cipher.updateAAD(binding.toByteArray())
        return String(cipher.doFinal(encoded, 12, encoded.size - 12))
    }
}

internal fun endpoint(raw: String): HttpUrl {
    require(raw.length in 10..256 && raw.none { it.isWhitespace() || it in "#@?\\" })
    val url = raw.toHttpUrl()
    require(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host.contains('.') && !url.host.endsWith(".local") && !url.host.endsWith(".localhost") &&
        url.host.any { it in 'a'..'z' } && url.query == null && url.fragment == null)
    return url
}

internal data class Remote(val id: String, val url: String, val sealedToken: String,
                           val active: Boolean = false, val allowed: Set<String> = emptySet()) {
    val host get() = endpoint(url).host
    fun credential(): String = Secrets.open(id + url, sealedToken)

    companion object {
        fun create(raw: String, token: String): Remote {
            val url = endpoint(raw.trim()).toString()
            val id = UUID.randomUUID().toString()
            return Remote(id, url, Secrets.seal(id + url, token))
        }
    }
}

internal fun Context.servers(): List<Remote> = runCatching {
    val items = JSONArray(toolsPrefs().getString("servers", "[]") ?: "[]")
    List(items.length()) { i ->
        val row = items.getJSONObject(i)
        val tools = row.getJSONArray("tools")
        Remote(row.getString("id"), endpoint(row.getString("url")).toString(),
            row.getString("auth"), row.getBoolean("active"), List(tools.length()) { tools.getString(it) }.toSet())
    }
}.getOrDefault(emptyList())

internal fun Context.saveServers(values: List<Remote>) {
    val list = JSONArray()
    values.forEach { remote ->
        list.put(JSONObject().put("id", remote.id).put("url", remote.url).put("auth", remote.sealedToken)
            .put("active", remote.active).put("tools", JSONArray(remote.allowed.toList())))
    }
    toolsPrefs().edit { putString("servers", list.toString()) }
}

internal data class Reply(val value: JSONObject?, val session: String?)

internal object RemoteTransport {
    private val inFlight = ConcurrentHashMap.newKeySet<Call>()
    private val client by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(18, TimeUnit.SECONDS)
            .dns(object : Dns {
                override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).also {
                    if (it.isEmpty() || !it.all(::isPublicAddress)) throw UnknownHostException("Public host required")
                }
            }).build()
    }
    fun stop() {
        inFlight.forEach { it.cancel() }
    }

    suspend fun post(remote: Remote, request: JSONObject, session: String?, version: String?): Reply {
        val token = remote.credential()
        val req = Request.Builder().url(endpoint(remote.url))
            .header("Accept", "application/json, text/event-stream")
            .apply {
                if (token.isNotEmpty()) header("Authorization", "Bearer $token")
                if (session != null) header("Mcp-Session-Id", session)
                if (version != null) header("MCP-Protocol-Version", version)
            }
            .post(request.toString().toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(req)
            inFlight.add(call)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    inFlight.remove(call)
                    continuation.resumeWithException(IOException("MCP network"))
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            require(it.isSuccessful)
                            val sid = it.header("Mcp-Session-Id")?.also { s -> require(s.length in 1..512 && s.all { c -> c.code in 33..126 }) }
                            val data = if (!request.has("id")) null else parse(it, request.getInt("id"))
                            Reply(data, sid)
                        }
                        continuation.resume(result)
                    } catch (_: Exception) {
                        continuation.resumeWithException(IOException("Invalid MCP message"))
                    } finally { inFlight.remove(call) }
                }
            })
        }
    }

    private fun parse(response: Response, id: Int): JSONObject {
        val source = requireNotNull(response.body).source()
        val raw = when (response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()) {
            "application/json" -> {
                check(!source.request(LIMIT + 1))
                source.readUtf8()
            }
            "text/event-stream" -> {
                var budget = LIMIT
                var result: String? = null
                val body = StringBuilder()
                while (budget > 0 && result == null) {
                    val line = source.readUtf8LineStrict(budget)
                    budget -= line.toByteArray().size + 1L
                    if (line.startsWith("data:")) body.appendLine(line.drop(5).trimStart())
                    if (line.isEmpty() && body.isNotEmpty()) {
                        val data = safeObject(body.toString())
                        if (data.opt("id") == id && !data.has("method")) result = body.toString()
                        body.clear()
                    }
                }
                requireNotNull(result)
            }
            else -> error("Content type")
        }
        val obj = safeObject(raw)
        require(obj.getString("jsonrpc") == "2.0" && obj.opt("id") == id && !obj.has("method") && !obj.has("error"))
        return obj
    }
}

internal fun safeObject(raw: String): JSONObject {
    require(raw.length <= LIMIT)
    var depth = 0
    var quote = false
    var escape = false
    for (c in raw) when {
        escape -> escape = false
        c == '\\' && quote -> escape = true
        c == '"' -> quote = !quote
        !quote && c in "'/#;" -> error("Invalid JSON")
        !quote && c in "[{" -> require(++depth <= 32)
        !quote && c in "]}" -> require(--depth >= 0)
    }
    require(!quote && depth == 0)
    return JSONObject(raw)
}

internal data class RpcTool(val name: String, val fields: String)

/** No remote instructions, resources or tool output are automatically exposed to the agent. */
internal class RpcSession(private val ctx: Context, private val remote: Remote?) {
    private val local = LocalRpc(ctx)
    private var version: String? = null
    private var session: String? = null
    private var nextRequest = 1

    private suspend fun send(method: String, params: JSONObject = JSONObject()): JSONObject {
        val req = JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params)
        if (!method.startsWith("notifications/")) req.put("id", nextRequest++)
        val response = if (remote == null) local.exchange(req) else {
            require(remote.active && ctx.servers().any { it == remote })
            val reply = RemoteTransport.post(remote, req, session, version)
            if (method == "initialize") session = reply.session
            reply.value
        }
        return response?.getJSONObject("result") ?: JSONObject()
    }

    private suspend fun start() {
        val params = JSONObject().put("protocolVersion", "2025-11-25")
            .put("clientInfo", JSONObject().put("name", "Mobile Workbench").put("version", "1.0"))
            .put("capabilities", JSONObject())
        version = send("initialize", params).getString("protocolVersion")
        require(version in listOf("2025-03-26", "2025-06-18", "2025-11-25"))
        send("notifications/initialized")
    }

    suspend fun discover(): List<RpcTool> {
        start()
        val result = send("tools/list").getJSONArray("tools")
        return List(result.length().coerceAtMost(50)) { i ->
            val item = result.getJSONObject(i)
            val name = item.getString("name")
            require(name.matches(Regex("""[A-Za-z0-9_.-]{1,96}""")))
            val fields = item.optJSONObject("inputSchema")?.optJSONObject("properties")
                ?.keys()?.asSequence()?.filter { it.matches(Regex("""[A-Za-z0-9_.-]{1,64}""")) }?.take(24)?.joinToString().orEmpty()
            RpcTool(name, fields)
        }.distinctBy { it.name }
    }

    suspend fun invoke(name: String, args: JSONObject): String {
        if (remote != null) require(name in remote.allowed)
        start()
        val result = send("tools/call", JSONObject().put("name", name).put("arguments", args))
        val blocks = result.optJSONArray("content") ?: JSONArray()
        val texts = List(blocks.length().coerceAtMost(8)) { i ->
            blocks.optJSONObject(i)?.takeIf { it.optString("type") == "text" }?.optString("text").orEmpty()
        }.joinToString("\n").trim()
        if (result.optBoolean("isError")) throw IllegalStateException("Tool error")
        val secret = remote?.credential().orEmpty()
        val scrubbed = if (secret.isNotEmpty()) texts.replace(secret, "•••") else texts
        return redacted(scrubbed.ifBlank { "표시할 텍스트가 없어요." })
    }
}
