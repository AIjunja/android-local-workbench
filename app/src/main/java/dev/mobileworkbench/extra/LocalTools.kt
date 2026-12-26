package dev.mobileworkbench.extra

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.StatFs
import androidx.core.content.edit
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

private data class Grant(val title: String, val body: String, val choice: CompletableDeferred<Boolean>)
private val pending = MutableStateFlow<Grant?>(null)
private var host = WeakReference<Activity>(null)

@Composable
fun ToolApprovalHost() {
    val current = LocalContext.current.activity() as? ComponentActivity ?: return
    DisposableEffect(current) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> host = WeakReference(current)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_DESTROY -> if (host.get() === current) {
                    pending.value?.choice?.complete(false)
                    host.clear()
                }
                else -> Unit
            }
        }
        current.lifecycle.addObserver(observer)
        onDispose {
            current.lifecycle.removeObserver(observer)
            if (host.get() === current) {
                host.clear()
                pending.value?.choice?.complete(false)
            }
        }
    }
    val prompt by pending.collectAsState()
    prompt?.let {
        Decision(it.title, it.body, "이번만 허용", { it.choice.complete(false) }) {
            it.choice.complete(current.ready())
        }
    }
}

internal fun Context.toolsPrefs() = getSharedPreferences("pocket_mcp", Context.MODE_PRIVATE)

internal enum class NativeTool(val wire: String, val label: String, val details: String) {
    DEVICE("device_info", "Android 버전", "Android 버전과 CPU 종류만 확인합니다."),
    SPACE("free_space", "저장 공간", "남은 저장 공간을 MB 단위로 확인합니다."),
    PRODUCT("calculator_multiply", "기본 계산기", "사용자의 승인으로 계산기 입력창을 지우고 정수 두 개를 곱합니다.");

    fun asJson(): JSONObject {
        val properties = JSONObject()
        val required = JSONArray()
        if (this == PRODUCT) for (key in listOf("left", "right")) {
            properties.put(key, JSONObject().put("type", "integer").put("minimum", 0).put("maximum", 999999))
            required.put(key)
        }
        return JSONObject().put("name", wire).put("description", details)
            .put("inputSchema", JSONObject().put("type", "object").put("properties", properties)
                .put("required", required).put("additionalProperties", false))
    }
    fun enabled(ctx: Context) = ctx.toolsPrefs().getBoolean("enabled", false) &&
        ctx.toolsPrefs().getBoolean(wire, false) &&
        (this != PRODUCT || (Phone.allowed.value && Phone.service.value != null))
}

private fun answer(text: String, failure: Boolean = false) = JSONObject().put("isError", failure)
    .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))

internal fun recordLog(ctx: Context, message: String) {
    val prefs = ctx.toolsPrefs()
    synchronized(prefs) {
        val now = java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.KOREA).format(java.util.Date())
        val lines = listOf("$now  " + message.take(100)) + prefs.getString("log", "").orEmpty().lines()
        prefs.edit { putString("log", lines.filter(String::isNotBlank).take(12).joinToString("\n")) }
    }
}

object Extras {
    private val commands = ConcurrentHashMap.newKeySet<Job>()
    internal fun start(job: Job) {
        commands.add(job)
        job.invokeOnCompletion { commands.remove(job) }
        job.start()
    }

    /** A session is opted in at both server and tool level. Every tools/call is approved separately. */
    fun listTools(context: Context): JSONArray = JSONArray().apply {
        NativeTool.entries.filter { it.enabled(context) }.forEach { put(it.asJson()) }
    }

    suspend fun callTool(context: Context, name: String, arguments: JSONObject): JSONObject =
        call(context, name, arguments, true)

    internal suspend fun call(context: Context, name: String, args: JSONObject, forAgent: Boolean): JSONObject =
        withContext(Dispatchers.Main.immediate) {
            val tool = NativeTool.entries.firstOrNull { it.wire == name && it.enabled(context) }
                ?: return@withContext answer("허용된 도구가 아니에요.", true)
            val sum = if (tool == NativeTool.PRODUCT) {
                if (args.length() != 2) return@withContext answer("정수 두 개가 필요해요.", true)
                val left = args.opt("left") as? Int
                val right = args.opt("right") as? Int
                if (left == null || right == null || left !in 0..999999 || right !in 0..999999)
                    return@withContext answer("0~999999 범위의 정수만 허용돼요.", true)
                Sum(left, right)
            } else {
                if (args.length() != 0) return@withContext answer("추가 입력을 허용하지 않아요.", true)
                null
            }
            val activity = host.get()?.takeIf { it.ready() }
                ?: return@withContext answer("앱을 열고 다시 요청하세요.", true)
            val body = tool.details + (sum?.let { "\n계산할 식  " + it.label } ?: "") +
                if (forAgent) "\n\n결과는 기기에서 실행한 CLI를 거쳐 Anthropic으로 전송될 수 있어요."
                else "\n\n이 결과는 기기에서만 표시해요."
            val request = Grant(tool.label + " 도구를 실행할까요?", body, CompletableDeferred())
            if (!pending.compareAndSet(null, request)) return@withContext answer("다른 요청 승인 대기 중", true)
            val accepted = try { withTimeoutOrNull(60000) { request.choice.await() } == true }
                finally { pending.compareAndSet(request, null) }
            if (!accepted || !activity.ready() || !tool.enabled(context)) {
                recordLog(context, tool.label + " · 거절 또는 만료")
                return@withContext answer("승인하지 않아 실행하지 않았어요.", true)
            }
            val result = when (tool) {
                NativeTool.DEVICE -> answer("Android " + Build.VERSION.RELEASE + " · " + Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
                NativeTool.SPACE -> answer((StatFs(context.filesDir.path).availableBytes / 1_000_000).toString() + " MB")
                NativeTool.PRODUCT -> if (Phone.multiply(activity, sum!!)) answer(sum.result.toString())
                    else answer("계산기에서 결과를 확인할 수 없어요.", true)
            }
            recordLog(context, tool.label + if (result.optBoolean("isError")) " · 실패" else " · 완료")
            result
        }

    fun stop(context: Context) {
        commands.forEach { it.cancel() }
        pending.value?.choice?.complete(false)
        Phone.disable()
        RemoteTransport.stop()
        Plans.pauseAll(context.applicationContext)
    }
}

/** In-process MCP transport. A fresh, private session is used for each foreground transaction. */
internal class LocalRpc(private val ctx: Context) {
    private var initialized = false
    private var ready = false

    suspend fun exchange(message: JSONObject): JSONObject? {
        require(ctx.toolsPrefs().getBoolean("enabled", false))
        require(message.optString("jsonrpc") == "2.0")
        val method = message.getString("method")
        val params = message.optJSONObject("params") ?: JSONObject()
        if (method == "notifications/initialized") {
            require(initialized && !message.has("id"))
            ready = true
            return null
        }
        val response = JSONObject().put("jsonrpc", "2.0").put("id", message.get("id"))
        val result = when {
            method == "initialize" && !initialized -> {
                initialized = true
                JSONObject().put("protocolVersion", "2025-06-18")
                    .put("capabilities", JSONObject().put("tools", JSONObject()))
                    .put("serverInfo", JSONObject().put("name", "Mobile Workbench").put("version", "1.0"))
            }
            ready && method == "tools/list" -> JSONObject().put("tools", Extras.listTools(ctx))
            ready && method == "tools/call" -> Extras.call(ctx, params.getString("name"),
                params.optJSONObject("arguments") ?: JSONObject(), false)
            else -> return response.put("error", JSONObject().put("code", -32601).put("message", "Method unavailable"))
        }
        return response.put("result", result)
    }
}
