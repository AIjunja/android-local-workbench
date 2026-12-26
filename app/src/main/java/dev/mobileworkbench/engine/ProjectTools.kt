package dev.mobileworkbench.engine

import dev.mobileworkbench.workspace.Workspaces
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only this gate holds a native project handle. The CLI and MCP servers get no Android file paths. */
internal class ProjectTools(
    private val workspace: Workspaces,
    private val root: File,
    private val emit: suspend (EngineEvent) -> Unit,
    private val approve: suspend (Approval) -> Boolean,
    private val extraTools: JSONArray,
    private val callExtra: suspend (String, JSONObject) -> JSONObject,
    private val command: suspend (EngineRequest) -> Pair<String, Boolean>
) {
    private val names = setOf("list_files", "read_file", "write_file", "replace_text", "check_syntax", "git_diff")
    private val external = mutableSetOf<String>()
    private val readable = mutableMapOf<String, String>()
    private var checkpointed = false

    fun list(): JSONArray {
        external.clear()
        val out = JSONArray()
        fun tool(name: String, info: String, vararg args: String) {
            val fields = JSONObject()
            args.forEach { fields.put(it, JSONObject().put("type", "string")) }
            out.put(JSONObject().put("name", name).put("description", info).put("inputSchema",
                JSONObject().put("type", "object").put("properties", fields)
                    .put("additionalProperties", false).put("required", JSONArray(args.toList()))))
        }
        tool("list_files", "List the current Mobile Workbench project, relative paths only.")
        tool("read_file", "Request a UTF-8 file from this project. Path must be relative.", "path")
        tool("write_file", "Propose a new UTF-8 file or a complete replacement for approval.", "path", "content")
        tool("replace_text", "Replace one exact, unique passage of the last read file for approval.", "path", "old", "new")
        tool("check_syntax", "Request approval to check syntax of a .py, .js, .cjs or .mjs file without running it.", "path")
        tool("git_diff", "Request approval to compare the working files to the app checkpoint with git diff.")
        for (i in 0 until extraTools.length()) {
            val item = extraTools.getJSONObject(i)
            val name = item.getString("name")
            if (name !in names && name.matches(Regex("[A-Za-z0-9_-]{1,64}")) && external.add(name)) out.put(item)
        }
        return out
    }

    private fun answer(text: String, error: Boolean = false) = JSONObject().put("isError", error)
        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))

    suspend fun call(name: String, args: JSONObject): JSONObject = try {
        when (name) {
            "list_files" -> {
                emit(EngineEvent(EventType.TOOL, "프로젝트 구조 확인 중"))
                answer(ProjectBoundary.files(root).take(800).joinToString("\n") { it.first }.ifEmpty { "(empty)" })
            }
            "read_file", "write_file", "replace_text" -> access(name, args)
            "git_diff", "check_syntax" -> {
                val request = if (name == "git_diff") EngineRequest(EngineKind.GIT_DIFF, root)
                else {
                    val path = args.getString("path")
                    val extension = ProjectBoundary.resolve(root, path).extension
                    val kind = if (extension == "py") EngineKind.PYTHON else EngineKind.NODE
                    EngineRequest(kind, root, prompt = path, checkSyntax = true)
                }
                val (text, failed) = command(request)
                answer(text, failed)
            }
            in external -> {
                emit(EngineEvent(EventType.TOOL, "연결 도구 사용 중 · $name"))
                callExtra(name, args)
            }
            else -> answer("지원하지 않는 도구예요", true)
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        answer("파일이나 도구를 처리하지 못했어요. 경로, 형식, 크기와 권한을 확인하세요.", true)
    }

    private suspend fun access(name: String, args: JSONObject): JSONObject {
        val path = args.getString("path")
        val f = ProjectBoundary.resolve(root, path)
        val existing = if (f.exists()) ProjectBoundary.readText(f) else null
        val hash = existing?.let { ProjectBoundary.digest(it.toByteArray()) }
        if (name == "read_file") {
            if (existing == null) return answer("파일이 없어요", true)
            if (existing.toByteArray().size > 300_000) return answer("300KB 이하 문서만 읽을 수 있어요", true)
            if (readable[path] != hash && !approve(Approval("파일 읽기", "$path\n이 파일 내용을 Claude에 보냅니다.")))
                return answer("사용자가 파일 읽기를 거절했어요", true)
            readable[path] = checkNotNull(hash)
            emit(EngineEvent(EventType.TOOL, "파일 읽는 중 · $path"))
            return answer(EnginePrivacy.mask(existing))
        }
        if (existing != null && readable[path] != hash)
            return answer("바뀐 내용을 덮어쓰지 않도록 먼저 read_file로 최신 파일을 읽어 주세요.", true)
        if (existing != null && EnginePrivacy.mask(existing) != existing)
            return answer("민감한 내용이 있어 채팅으로 이 파일을 수정할 수 없어요", true)
        val next = if (name == "replace_text") {
            val old = args.getString("old")
            if (existing == null || old.isEmpty() || !existing.contains(old) || existing.indexOf(old) != existing.lastIndexOf(old))
                return answer("수정할 문구가 한 번만 나와야 해요", true)
            existing.replaceFirst(old, args.getString("new"))
        } else args.getString("content")
        if (next == existing) return answer("변경 사항이 없어요")
        require('\u0000' !in next && next.toByteArray().size <= 256 * 1024)
        val title = if (existing == null) "파일 만들기" else "파일 변경"
        val preview = if (name == "replace_text") "- ${args.getString("old")}\n+ ${args.getString("new")}" else next
        if (!approve(Approval(title, EnginePrivacy.mask("$path\n\n$preview"))))
            return answer("사용자가 변경을 거절했어요. 같은 변경을 자동 재시도하지 마세요.", true)
        currentCoroutineContext().ensureActive()
        require(ProjectBoundary.resolve(root, path) == f)
        if (f.exists() != (existing != null) || (f.exists() && ProjectBoundary.readText(f) != existing))
            return answer("검토 중에 파일이 바뀌었어요. 다시 읽어 주세요.", true)
        // Preserve the last diff for rejected edits and read-only conversations.
        if (!checkpointed) {
            workspace.checkpoint(root)
            checkpointed = true
        }
        workspace.edit(root, path, existing, next)
        check(ProjectBoundary.readText(f) == next)
        readable[path] = ProjectBoundary.digest(next.toByteArray())
        emit(EngineEvent(EventType.FILE, path))
        return answer("승인 후 저장함 · $path")
    }
}
