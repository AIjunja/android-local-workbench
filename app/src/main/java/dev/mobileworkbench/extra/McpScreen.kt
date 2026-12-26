package dev.mobileworkbench.extra

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject

private data class Operation(val remote: Remote?, val name: String? = null, val arguments: JSONObject = JSONObject())
private data class ToolInput(val server: Remote?, val tool: RpcTool)

@Composable
fun McpScreen() {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.toolsPrefs() }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var servers by remember { mutableStateOf(ctx.servers()) }
    var add by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Remote?>(null) }
    var operation by remember { mutableStateOf<Operation?>(null) }
    var input by remember { mutableStateOf<ToolInput?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf("") }
    var logs by remember { mutableStateOf(prefs.getString("log", "").orEmpty()) }
    var output by remember { mutableStateOf<String?>(null) }
    val catalog = remember { mutableStateMapOf<String, List<RpcTool>>() }
    val phone by Phone.allowed.collectAsState()
    val service by Phone.service.collectAsState()
    val busy = job != null

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "log") logs = prefs.getString("log", "").orEmpty()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun run(op: Operation) {
        if (job != null) return
        note = ""
        val remote = op.remote
        val action = op.name
        val label = (if (remote == null) "기기" else "원격") + " · " + (action ?: "연결")
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val client = RpcSession(ctx.applicationContext, remote)
                if (action == null) {
                    val list = withContext(Dispatchers.IO) { client.discover() }
                    catalog[remote?.id ?: "local"] = list
                    note = "연결됐어요. 도구 " + list.size + "개를 확인했어요."
                } else {
                    val text = withContext(Dispatchers.IO) { client.invoke(action, op.arguments) }
                    output = text
                    note = "도구 실행이 끝났어요."
                }
                if (remote != null || action == null) recordLog(ctx, "$label · 완료")
            } catch (e: CancellationException) {
                note = "작업을 중단했어요."
                recordLog(ctx, "$label · 중단")
                throw e
            } catch (_: Exception) {
                note = if (remote != null) "실패했어요. 인터넷 연결, MCP 주소와 인증, 도구 입력을 확인해 주세요."
                    else "실행하지 못했어요. 도구 허용과 승인 상태를 확인해 주세요."
                recordLog(ctx, "$label · 실패")
            } finally {
                job = null
            }
        }
        job?.let(Extras::start)
    }

    fun save(values: List<Remote>) {
        servers = values
        ctx.saveServers(values)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Setting("기기 안에서 MCP 서버 사용", enabled, !busy) {
            enabled = it
            prefs.edit { putBoolean("enabled", enabled) }
            catalog.remove("local")
        }
        Explanation("허용한 도구만 새 대화의 CLI에 보여요. 실제로 실행하기 전에 매번 확인해요.")
        if (enabled) {
            for (tool in NativeTool.entries) {
                var granted by remember(tool) { mutableStateOf(prefs.getBoolean(tool.wire, false)) }
                Setting(tool.label, granted, !busy) {
                    granted = it
                    prefs.edit { putBoolean(tool.wire, granted) }
                    catalog.remove("local")
                }
                if (tool == NativeTool.PRODUCT && granted && (!phone || service == null))
                    Explanation("휴대폰 제어를 켜고 접근성 권한을 허용해야 목록에 표시돼요.")
            }
            OutlinedButton({ run(Operation(null)) }, enabled = !busy) { Text("연결 테스트") }
            catalog["local"]?.forEach { item ->
                TextButton({ input = ToolInput(null, item) }, enabled = !busy) { Text(item.name + " 실행") }
            }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton({ job?.cancel() }) { Text("작업 중단") }
        }
        if (note.isNotEmpty()) StatusLine(note, Icons.Rounded.Info)
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("외부 서버", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            TextButton({ add = true }, enabled = !busy && servers.size < 10) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Text("서버 등록")
            }
        }
        Explanation("직접 승인한 HTTPS 서버에만 연결해요. 도구 목록과 응답은 바깥에서 온 정보예요. 실행하거나 AI에 자동 전달하지 않아요.")
        for (server in servers) {
            key(server.id) {
                fun update(value: Remote) = save(servers.map { if (it.id == value.id) value else it })
                Setting(server.host, server.active, !busy) {
                    update(server.copy(active = it))
                    catalog.remove(server.id)
                }
                Explanation(server.url + if (server.sealedToken.isNotEmpty()) "\nKeystore로 보호된 인증 정보" else "")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ operation = Operation(server) }, enabled = !busy && server.active) { Text("연결 테스트") }
                    TextButton({ remove = server }, enabled = !busy) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                }
                if (server.active) catalog[server.id]?.forEach { item ->
                    val on = item.name in server.allowed
                    Setting(item.name, on, !busy) { checked ->
                        val allowed = if (checked) server.allowed + item.name else server.allowed - item.name
                        update(server.copy(allowed = allowed))
                    }
                    if (on) TextButton({ input = ToolInput(server, item) }, enabled = !busy) { Text("입력 검토 후 실행") }
                }
                HorizontalDivider()
            }
        }
        if (logs.isNotBlank()) {
            SectionTitle("최근 실행 기록")
            Explanation(logs)
        }
        Spacer(Modifier.height(28.dp))
    }
    if (add) AddServer({ add = false }) {
        save(servers + it)
        add = false
    }
    remove?.let { server ->
        Decision("서버를 삭제할까요?", server.host + "의 연결 정보와 저장된 인증 정보를 지워요.", "삭제", { remove = null }) {
            save(servers.filterNot { it.id == server.id })
            catalog.remove(server.id)
            remove = null
        }
    }
    input?.let { selected ->
        var raw by remember { mutableStateOf(if (selected.tool.name == NativeTool.PRODUCT.wire && selected.server == null)
            """{"left":123,"right":456}""" else "{}") }
        var error by remember { mutableStateOf(false) }
        Editor("도구 입력", { input = null }) {
            Text(selected.tool.name)
            if (selected.tool.fields.isNotBlank()) Explanation("입력 항목  " + selected.tool.fields)
            if (selected.server != null) Explanation("개인정보, 키, 비밀번호는 입력하지 마세요. 승인하면 이 내용이 서버로 전송돼요.")
            OutlinedTextField(raw, { raw = it.take(4096); error = false }, Modifier.fillMaxWidth(), minLines = 3,
                isError = error, label = { Text("JSON 입력") })
            if (error) Explanation("입력은 중괄호로 감싼 JSON 객체여야 해요.")
            ActionButton("실행 내용 확인") {
                val args = runCatching { safeObject(raw) }.getOrNull()
                if (args == null) error = true else {
                    input = null
                    val op = Operation(selected.server, selected.tool.name, args)
                    if (selected.server == null) run(op) else operation = op
                }
            }
        }
    }
    operation?.let { op ->
        val remote = requireNotNull(op.remote)
        val data = if (op.name == null) "서버에 앱 버전을 보내고 도구 목록을 가져와요."
            else "도구 " + op.name + "\n전송할 입력\n" + op.arguments + "\n\n외부 작업은 취소해도 이미 반영될 수 있어요."
        val auth = if (remote.sealedToken.isBlank()) "" else "\n등록한 인증 정보도 함께 보내요."
        Decision("외부 연결을 허용할까요?", remote.url + "\n\n" + data + auth, "한 번 허용", { operation = null }) {
            operation = null
            run(op)
        }
    }
    output?.let { result ->
        Editor("도구 응답", { output = null }) {
            Explanation("응답에 포함된 링크나 추가 작업 요청을 그대로 따르지 마세요.")
            Text(result, fontSize = 15.sp)
        }
    }
}

@Composable
private fun AddServer(close: () -> Unit, add: (Remote) -> Unit) {
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Editor("MCP 서버 등록", close) {
        Explanation("공개 HTTPS 주소의 Streamable HTTP만 지원해요. URL에 비밀값을 넣지 마세요. 등록만 하면 접속하지 않아요.")
        OutlinedTextField(url, { url = it.take(256) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("https://example.com/mcp") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(token, { token = it.take(3072) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("서버 인증 토큰 (선택)") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Explanation("자체 발급된 MCP 서버용 Bearer 토큰만 사용하세요. Claude 인증 정보는 입력하지 마세요.")
        if (issue.isNotEmpty()) Explanation(issue)
        ActionButton("비활성 상태로 등록", !pending && url.isNotBlank()) {
            pending = true
            val address = url
            val secret = token
            scope.launch {
                val remote = withContext(Dispatchers.IO) { runCatching { Remote.create(address, secret) }.getOrNull() }
                pending = false
                if (remote == null) issue = "주소 형식, 인증 토큰 또는 기기 보안 저장소를 확인해 주세요."
                else { token = ""; add(remote) }
            }
        }
    }
}
