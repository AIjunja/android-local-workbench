package dev.mobileworkbench.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import java.io.EOFException
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import dev.mobileworkbench.workspace.Workspaces
import dev.mobileworkbench.extra.Extras
import org.json.JSONObject

class TermuxEngine(context: Context) : AgentEngine {
    companion object {
        const val PERMISSION = "com.termux.permission.RUN_COMMAND"
        private const val PACKAGE = "com.termux"
        // Authenticate the F-Droid app before sending any launch secret.
        private const val FDROID_CERT = "228fb2cfe90831c1499ec3ccaf61e96e8e1ce70766b9474672ce427334d41c42"
        private const val TERMUX = "/data/data/com.termux/files"
        private const val ACTION = "com.termux.RUN_COMMAND"
        private val localKinds = setOf(EngineKind.PYTHON, EngineKind.NODE, EngineKind.PYTHON_SERVER,
            EngineKind.VITE, EngineKind.NPM_INSTALL, EngineKind.GIT_STATUS, EngineKind.GIT_DIFF)
    }

    private val app = context.applicationContext
    private val running = AtomicBoolean()
    @Volatile private var stopped = false
    @Volatile private var server: ServerSocket? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var child: TermuxEngine? = null

    @Suppress("DEPRECATION")
    fun isInstalled() = runCatching {
        app.packageManager.getApplicationInfo(PACKAGE, 0).enabled
    }.getOrDefault(false)

    fun hasPermission() = app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun isTrusted() = runCatching {
        app.packageManager.hasSigningCertificate(PACKAGE,
            FDROID_CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
            PackageManager.CERT_INPUT_SHA256)
    }.getOrDefault(false)

    private fun launch(arguments: Array<String>, secret: String? = null) {
        check(isTrusted()) { "확인된 F-Droid 서명의 Termux만 연결할 수 있어요." }
        check(isInstalled() && hasPermission()) { "Termux 설치와 명령 실행 권한을 확인하세요." }
        val intent = Intent(ACTION).setClassName(PACKAGE, "com.termux.app.RunCommandService")
            .putExtra("${ACTION}_PATH", "$TERMUX/usr/bin/bash")
            .putExtra("${ACTION}_ARGUMENTS", arguments)
            .putExtra("${ACTION}_WORKDIR", "$TERMUX/home")
            .putExtra("${ACTION}_BACKGROUND", secret != null)
            .putExtra("${ACTION}_BACKGROUND_CUSTOM_LOG_LEVEL", "0")
            .putExtra("${ACTION}_COMMAND_LABEL", "Mobile Workbench")
        if (secret != null) intent.putExtra("${ACTION}_STDIN", secret)
        else intent.putExtra("${ACTION}_SESSION_ACTION", "0")
        checkNotNull(app.startForegroundService(intent)) { "Termux 명령 서비스를 찾을 수 없어요." }
    }

    /** No socket, stdin injection, callback, or output capture for interactive authentication. */
    fun login() {
        check(dev.mobileworkbench.BuildConfig.AGENT_LAB)
        launch(arrayOf("--noprofile", "--norc", "-c",
            "exec proot-distro login --isolated mobileworkbench -- /root/.local/bin/claude auth login"))
        app.packageManager.getLaunchIntentForPackage(PACKAGE)?.let {
            app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun stop() {
        stopped = true
        child?.stop()
        runCatching { socket?.close() }
        runCatching { server?.close() }
    }

    override suspend fun run(request: EngineRequest, emit: suspend (EngineEvent) -> Unit,
                             approve: suspend (Approval) -> Boolean): Unit = withContext(Dispatchers.IO) {
        if (!dev.mobileworkbench.BuildConfig.AGENT_LAB &&
            request.kind !in localKinds && request.kind != EngineKind.INSTALL_RUNTIME) {
            emit(EngineEvent(EventType.ERROR, "이 빌드에서 외부 AI 실행은 꺼져 있어요."))
            return@withContext
        }
        if (!running.compareAndSet(false, true)) {
            emit(EngineEvent(EventType.ERROR, "실행 중인 작업을 먼저 중단하세요."))
            return@withContext
        }
        stopped = false
        try {
            check(isInstalled()) { "Termux를 설치하고 한 번 열어 주세요." }
            check(hasPermission()) { "설정에서 Termux 명령 실행 권한을 허용하세요." }
            val root = request.project?.let { dir ->
                val base = File(app.filesDir, "projects").canonicalFile
                check(dir.canonicalFile.parentFile == base && dir.isDirectory &&
                    !java.nio.file.Files.isSymbolicLink(dir.toPath())) { "앱 프로젝트 폴더를 확인하세요." }
                dir.canonicalFile
            }
            if (request.kind in localKinds || request.kind == EngineKind.CHAT)
                check(root != null) { "먼저 프로젝트를 선택해 주세요." }
            if (request.kind in localKinds && !authorizeLocal(request, root!!, approve)) {
                emit(EngineEvent(EventType.ERROR, "사용자가 실행을 거절했어요."))
                return@withContext
            }
            if (stopped) return@withContext
            val token = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteArray(32).also { SecureRandom().nextBytes(it) })
            val listener = ServerSocket(0, 3, InetAddress.getByName("127.0.0.1"))
            server = listener
            val shell = app.assets.open("runtime/start.sh").bufferedReader().use { it.readText() }
            val guest = app.assets.open("runtime/worker.py").bufferedReader().use { it.readText() }
            emit(EngineEvent(EventType.STATUS, "이 기기의 Termux에 연결 중"))
            if (stopped) return@withContext
            launch(arrayOf("--noprofile", "--norc", "-c", shell, "mobileworkbench",
                listener.localPort.toString(), request.kind.name, guest), token)
            val input = accept(listener, token)
            listener.close()
            val connection = checkNotNull(socket)
            connection.soTimeout = 30 * 60 * 1000
            val output = connection.sink().buffer()
            val tools = if (request.kind == EngineKind.CHAT) ProjectTools(Workspaces(app), root!!, emit, approve,
                Extras.listTools(app), { name, args -> Extras.callTool(app, name, args) }) { nested ->
                val runner = TermuxEngine(app)
                child = runner
                val outputText = StringBuilder()
                var success = false
                try {
                    if (!stopped) runner.run(nested, { update ->
                        when (update.type) {
                            EventType.ERROR, EventType.RESULT, EventType.LOG -> {
                                if (update.type == EventType.RESULT) success = true
                                if (outputText.length < 48 * 1024) outputText.appendLine(update.text)
                            }
                            else -> emit(EngineEvent(EventType.TOOL, update.text))
                        }
                    }) { permission ->
                        val granted = approve(permission.copy(detail = permission.detail +
                            "\n\n명령 실행 결과를 Claude에 보냅니다."))
                        if (granted) emit(EngineEvent(EventType.TOOL,
                            if (nested.checkSyntax) "문법 검사 중 · ${nested.prompt}" else "Git 변경 사항 비교 중"))
                        granted && !stopped
                    }
                } finally {
                    child = null
                }
                EnginePrivacy.mask(outputText.toString()) to !success
            } else null
            val header = JSONObject().put("kind", request.kind.name)
                .put("prompt", request.prompt).put("model", request.model)
                .put("checkSyntax", request.checkSyntax)
                .put("session", request.sessionId).put("tools", tools?.list())
                .put("project", root?.let { ProjectBoundary.digest(it.name.toByteArray()) })
            request.image?.let { bytes ->
                require(request.kind == EngineKind.CHAT && bytes.size in 1..4_194_304) {
                    "4MB 이하 이미지를 선택하세요."
                }
                val mime = when {
                    bytes.take(3) == listOf<Byte>(-1, -40, -1) -> "image/jpeg"
                    bytes.take(4) == listOf<Byte>(-119, 80, 78, 71) -> "image/png"
                    bytes.size >= 6 && String(bytes, 0, 3) == "GIF" -> "image/gif"
                    bytes.size >= 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "image/webp"
                    else -> throw IllegalArgumentException("JPEG, PNG, GIF, WebP 형식만 첨부할 수 있어요.")
                }
                header.put("image", JSONObject().put("type", "base64").put("media_type", mime)
                    .put("data", Base64.getEncoder().encodeToString(bytes)))
            }
            output.send(header)
            if (request.kind == EngineKind.GIT_DIFF || request.kind == EngineKind.GIT_STATUS) {
                val current = ProjectBoundary.files(root!!).toMap()
                val previous = current.toMutableMap()
                Workspaces(app).differences(root).forEach { change ->
                    val key = change.relative
                    if (runCatching { ProjectBoundary.validate(key) }.isSuccess) {
                        if (change.previous == null) previous.remove(key) else previous[key] = change.previous
                    }
                }
                upload(previous, output)
                upload(current, output)
            } else if (request.kind in localKinds) upload(ProjectBoundary.files(root!!).toMap(), output)
            while (!stopped) {
                currentCoroutineContext().ensureActive()
                val obj = JSONObject(input.readUtf8LineStrict(4L * 1024 * 1024))
                val kind = obj.getString("type")
                if (kind == "MCP") {
                    checkNotNull(tools)
                    val reply = tools.call(obj.getString("name"), obj.getJSONObject("args"))
                    if (!stopped) output.send(JSONObject().put("id", obj.getString("id")).put("result", reply))
                    continue
                }
                val type = EventType.valueOf(kind)
                val value = obj.getString("text")
                if (type == EventType.URL) check(Regex("""http://127\.0\.0\.1:\d{4,5}/[a-f0-9]{48}/""").matches(value))
                if (type == EventType.SESSION) check(Regex("[a-fA-F0-9-]{36}").matches(value))
                emit(EngineEvent(type, EnginePrivacy.mask(value)))
                if (type == EventType.RESULT || type == EventType.ERROR) break
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            if (!stopped) {
                val error = when (e) {
                    is SocketTimeoutException -> "Termux 응답이 없어요. 앱을 열어 외부 명령 허용 후 다시 시도하세요."
                    is EOFException -> "연결이 끊겼어요. Termux에서 설치 상태와 배터리 제한을 확인하세요."
                    is SecurityException -> "Termux의 명령 실행 권한과 외부 앱 허용을 확인하세요."
                    is IllegalStateException, is IllegalArgumentException -> e.message ?: "입력과 설치 상태를 확인하세요."
                    else -> "기기 내 실행에 실패했어요. Termux에서 개발 환경을 다시 확인하세요."
                }
                emit(EngineEvent(EventType.ERROR, EnginePrivacy.mask(error)))
            }
        } finally {
            runCatching { socket?.close() }
            runCatching { server?.close() }
            socket = null
            server = null
            running.set(false)
        }
        Unit
    }

    private suspend fun authorizeLocal(r: EngineRequest, root: File, approve: suspend (Approval) -> Boolean): Boolean {
        val command = when (r.kind) {
            EngineKind.PYTHON, EngineKind.NODE -> {
                val script = ProjectBoundary.resolve(root, r.prompt)
                val py = r.kind == EngineKind.PYTHON
                require(script.isFile && if (py) script.extension == "py" else script.extension in setOf("js","mjs","cjs")) {
                    "실행할 코드 파일을 확인하세요."
                }
                val executable = if (r.checkSyntax) {
                    if (py) "python3 -I -m py_compile " else "node --check "
                } else if (py) "python3 " else "node "
                executable + "./" + r.prompt
            }
            EngineKind.GIT_DIFF -> "git diff --no-index (앱의 기준본과 비교)"
            EngineKind.GIT_STATUS -> "git diff --no-index --name-status (변경 목록)"
            EngineKind.PYTHON_SERVER -> "Python http.server · 127.0.0.1"
            EngineKind.NPM_INSTALL -> "npm install --ignore-scripts · npm 레지스트리에 접속"
            EngineKind.VITE -> "Vite · 127.0.0.1"
            else -> return false
        }
        return approve(Approval("기기에서 실행", "${root.name}\n$command\n\n" +
            "프로젝트 사본이 Termux로 넘어갑니다. 실행 코드는 Termux 데이터와 인터넷에 접근할 수 있고, " +
            "미리보기 링크를 아는 기기 내 다른 앱도 열 수 있어요. 직접 검토하고 신뢰한 프로젝트만 허용하세요."))
    }

    private suspend fun accept(listener: ServerSocket, token: String): BufferedSource {
        val until = SystemClock.elapsedRealtime() + 25_000
        listener.soTimeout = 1000
        while (!stopped && SystemClock.elapsedRealtime() < until) {
            currentCoroutineContext().ensureActive()
            val candidate = try { listener.accept() } catch (_: SocketTimeoutException) { continue }
            socket = candidate
            val stream = candidate.source().buffer()
            candidate.soTimeout = 1500
            val auth = runCatching { stream.readUtf8LineStrict(128) }.getOrNull()
            if (auth != null && MessageDigest.isEqual(token.toByteArray(), auth.toByteArray())) return stream
            candidate.close()
        }
        throw SocketTimeoutException()
    }

    private fun BufferedSink.send(obj: JSONObject) {
        writeUtf8(obj.toString()).writeByte('\n'.code).flush()
    }

    private suspend fun upload(files: Map<String, File>, sink: BufferedSink) {
        var total = 0L
        var count = 0
        for ((path, file) in files) {
            currentCoroutineContext().ensureActive()
            total += file.length()
            require(++count <= 800 && total <= 24L * 1024 * 1024 && file.length() <= ProjectBoundary.maxFile) {
                "실행은 800개, 합계 24MB, 파일당 2MB 이하 프로젝트에서 가능해요."
            }
            val data = Base64.getEncoder().encodeToString(file.readBytes())
            sink.send(JSONObject().put("path", path).put("data", data))
        }
        sink.send(JSONObject().put("end", true))
    }
}
