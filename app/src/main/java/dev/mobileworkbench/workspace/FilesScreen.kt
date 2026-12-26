package dev.mobileworkbench.workspace

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File

internal class Editor(val path: String, val original: String?) {
    var text by mutableStateOf(original.orEmpty())
}
internal class FileBuffer : ViewModel() {
    var editor by mutableStateOf<Editor?>(null)
}
private data class Inspection(val change: Change, val expected: ByteArray?, val rows: List<DiffRow>)

private fun inspect(change: Change): Inspection {
    val current = change.current?.readBytes()
    val lines = runCatching {
        require((current?.size ?: 0) <= Limits.EDIT_SIZE)
        compareLines(change.previous?.readUtf8(), current?.let(::utf8))
    }.getOrElse { listOf(DiffRow("", "바이너리 또는 256KB를 넘는 파일은 줄별 비교를 지원하지 않아요.")) }
    return Inspection(change, current, lines)
}

@Composable
fun FilesScreen(project: File, onChat: (String) -> Unit, onPreview: () -> Unit, onRun: (String) -> Unit) {
    val context = LocalContext.current
    val tasks = rememberTasks()
    val repo = tasks.repo
    val colors = MaterialTheme.colorScheme
    val key = project.name
    var folder by rememberSaveable(key) { mutableStateOf("") }
    var tab by rememberSaveable(key) { mutableIntStateOf(0) }
    var entries by remember(key) { mutableStateOf<List<File>>(emptyList()) }
    var changes by remember(key) { mutableStateOf<List<Change>>(emptyList()) }
    val buffer = viewModel<FileBuffer>(key = "source:$key")
    var diff by remember(key) { mutableStateOf<Inspection?>(null) }
    var dialog by rememberSaveable(key) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var incoming by remember { mutableStateOf<Imported?>(null) }
    val source = remember(key) { repo.origin(project) }

    fun reload() {
        val current = folder
        tasks.run({ repo.contents(project, current) to repo.differences(project) }) { (files, changed) ->
            entries = files
            changes = changed
        }
    }
    fun open(path: String) {
        tasks.run({
            val file = project.child(path)
            Editor(path, if (file.exists()) file.readUtf8() else null)
        }) { buffer.editor = it }
    }
    fun done(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun parent() { folder = folder.substringBeforeLast('/', "") }
    LaunchedEffect(folder, project) { reload() }
    BackHandler(folder.isNotEmpty() || tab == 1) { if (tab == 1) tab = 0 else parent() }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) tasks.run({
            val out = context.contentResolver.openOutputStream(uri) ?: error("내보낼 파일을 열 수 없어요.")
            out.use { repo.export(project, it) }
        }) { done("ZIP으로 내보냈어요.") }
    }

    val opened = buffer.editor
    val reviewed = diff
    if (opened != null) {
        SourceEditor(opened, close = { buffer.editor = null }, save = { value ->
            tasks.run({ repo.edit(project, opened.path, opened.original, value) }) {
                buffer.editor = null
                done("파일을 저장했어요.")
                reload()
            }
        }, onRun = onRun, onPreview = onPreview, onChat = onChat)
    } else if (reviewed != null) {
        ChangeViewer(reviewed, close = { diff = null }, restore = {
            tasks.run({ repo.restore(project, reviewed.change, reviewed.expected) }) {
                diff = null
                done("기준점으로 되돌렸어요.")
                reload()
            }
        })
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPreview, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("미리보기")
                }
                FilledTonalButton(onClick = { onChat("") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Chat, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if(dev.mobileworkbench.BuildConfig.AGENT_LAB) "채팅" else "작업 도구")
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreHoriz, "프로젝트 메뉴") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("CLAUDE.md 편집") }, onClick = { menu = false; open("CLAUDE.md") })
                        DropdownMenuItem(text = { Text("ZIP 내보내기") }, onClick = { menu = false; dialog = "export" })
                        DropdownMenuItem(text = { Text("새 기준점 저장") }, onClick = { menu = false; dialog = "checkpoint" })
                        if (source != null) DropdownMenuItem(text = { Text("GitHub 새 사본 가져오기") },
                            onClick = { menu = false; dialog = "github" })
                        DropdownMenuItem(text = { Text("새로고침") }, onClick = { menu = false; reload() })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            SplitTabs(listOf("파일", "변경 사항 ${changes.size}"), tab) {
                tab = it
                if (it == 1) reload()
            }
            if (tab == 0) {
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (folder.isNotEmpty()) IconButton(::parent) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "상위 폴더")
                    }
                    Text(folder.ifEmpty { "프로젝트 폴더" }, Modifier.weight(1f), fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { dialog = "add" }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Text("추가")
                    }
                }
                LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 30.dp)) {
                    if (entries.isEmpty() && !tasks.busy) item {
                        Spacer(Modifier.height(24.dp))
                        Title("아직 비어 있어요")
                        Spacer(Modifier.height(8.dp))
                        Hint("추가를 눌러 파일이나 폴더를 만들어 보세요.")
                        if (folder.isEmpty()) {
                            Spacer(Modifier.height(18.dp))
                            ChoiceRow(Icons.AutoMirrored.Rounded.NoteAdd, "index.html 만들기", "웹앱의 첫 화면", { open("index.html") })
                            ChoiceRow(Icons.AutoMirrored.Rounded.NoteAdd, "CLAUDE.md 작성", "작업할 때 지킬 규칙", { open("CLAUDE.md") })
                        }
                    }
                    items(entries, key = { it.path }) { file ->
                        val path = file.relativeTo(project.canonicalFile).invariantSeparatorsPath
                        val icon = when {
                            file.isDirectory -> Icons.Rounded.Folder
                            file.extension.lowercase() in setOf("html", "css", "ts", "js", "py", "kt", "tsx", "json") -> Icons.Rounded.Code
                            file.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") -> Icons.Rounded.Image
                            else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                        }
                        ChoiceRow(icon, file.name, if (file.isDirectory) "폴더" else size(file.length()), onClick = {
                            if (file.isDirectory) folder = path else open(path)
                        }) {
                            val label = changes.firstOrNull { it.relative == path }?.type
                            if (label != null) Text(label, color = colors.primary, fontSize = 13.sp)
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.outline)
                        }
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(vertical = 16.dp)) {
                    item {
                        Hint("앱에 마지막으로 저장한 기준점과 비교해요. 기준점을 갱신하면 지금 파일이 새 기준이 돼요.")
                        Spacer(Modifier.height(14.dp))
                        if (changes.isEmpty()) Text("바뀐 파일이 없어요.", fontSize = 15.sp)
                    }
                    items(changes, key = { it.relative }) { change ->
                        ChoiceRow(Icons.Rounded.Difference, change.relative, change.type, {
                            tasks.run({ inspect(change) }) { diff = it }
                        })
                    }
                }
            }
        }
    }

    when (dialog) {
        "export" -> PromptDialog("ZIP 내보내기", "위치 선택", { dialog = "" }, {
            dialog = ""
            export.launch("${project.name}.zip")
        }) {
            Text("소스 파일을 선택한 위치에 저장해요. 클라우드 위치를 고르면 기기 밖으로 전송될 수 있어요.")
            Hint("스킬과 대화, .env, .git, 빌드 파일은 제외해요. 코드 안에 비밀값이 없는지 확인해 주세요.")
        }
        "checkpoint" -> PromptDialog("기준점을 갱신할까요?", "갱신", { dialog = "" }, {
            dialog = ""
            tasks.run({ repo.checkpoint(project) }) { reload() }
        }, dangerous = true) {
            Text("현재 소스를 새 비교 기준으로 저장해요. 이전 기준점으로는 되돌릴 수 없어요.")
        }
        "add" -> ChoiceDialog("새로 만들기", { dialog = "" }) {
            ChoiceRow(Icons.AutoMirrored.Rounded.NoteAdd, "파일", onClick = { dialog = "file" })
            ChoiceRow(Icons.Rounded.CreateNewFolder, "폴더", onClick = { dialog = "folder" })
        }
        "file", "folder" -> {
            var input by rememberSaveable { mutableStateOf("") }
            val isFolder = dialog == "folder"
            PromptDialog(if (isFolder) "새 폴더" else "새 파일", if (isFolder) "만들기" else "편집하기", { dialog = "" }, {
                val name = input.trim()
                val path = if (folder.isEmpty()) name else "$folder/$name"
                tasks.run({
                    safeSegment(name)
                    if (isFolder) repo.addFolder(project, path)
                    else require(!project.child(path).exists()) { "같은 이름의 파일이 있어요." }
                }) {
                    dialog = ""
                    if (isFolder) reload() else buffer.editor = Editor(path, null)
                }
            }, input.isNotBlank()) {
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (isFolder) "폴더 이름" else "확장자를 포함한 파일 이름") },
                    placeholder = { Text(if (isFolder) "assets" else "index.html") })
            }
        }
        "github" -> GitHubDialog(tasks, { dialog = "" }, { incoming = it }, source.orEmpty())
    }
    incoming?.let { incomingData ->
        ProjectDialog(tasks, incomingData, { incoming = null }) { newProject ->
            incoming = null
            done("프로젝트 목록에 ${newProject.name} 사본을 만들었어요.")
        }
    }
    tasks.Feedback()
}

private fun size(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${(bytes + 1023) / 1024} KB"

@Composable
private fun SourceEditor(
    editor: Editor, close: () -> Unit, save: (String) -> Unit, onRun: (String) -> Unit,
    onPreview: () -> Unit, onChat: (String) -> Unit
) {
    val text = editor.text
    val context = LocalContext.current
    var warn by remember { mutableStateOf(false) }
    val dirty = text != editor.original
    fun leave() { if (dirty) warn = true else close() }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(::leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "편집 닫기") }
            Text(editor.path, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { save(text) }, enabled = dirty) { Text("저장") }
        }
        OutlinedTextField(
            value = text, onValueChange = {
                if (it.length <= Limits.EDIT_SIZE) editor.text = it
                else Toast.makeText(context, "256KB까지만 편집할 수 있어요.", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp),
            placeholder = { Text(if (editor.path == "CLAUDE.md") "이 프로젝트에서 지킬 규칙을 적어 주세요." else "코드를 입력해 주세요.") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false
            )
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Hint("${1 + text.count { it == '\n' }}줄  ·  ${size(text.toByteArray().size.toLong())}", Modifier.weight(1f))
            if (editor.path.substringAfterLast('.').lowercase() in setOf("py", "js")) {
                TextButton(onClick = { onRun(editor.path) }, enabled = !dirty) { Text("실행") }
            } else if (editor.path == "index.html") {
                TextButton(onClick = onPreview, enabled = !dirty) { Text("미리보기") }
            }
            if(dev.mobileworkbench.BuildConfig.AGENT_LAB) TextButton(onClick = { onChat("${editor.path} 파일을 확인하고 ") }, enabled = !dirty) { Text("AI에게 요청") }
        }
    }
    if (warn) PromptDialog("편집을 그만할까요?", "그만하기", { warn = false }, close, dangerous = true) {
        Text("저장하지 않은 내용은 사라져요.")
    }
}

@Composable
private fun ChangeViewer(review: Inspection, close: () -> Unit, restore: () -> Unit) {
    val change = review.change
    var warn by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "변경 목록으로") }
            Text(change.relative, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { warn = true }) { Text("되돌리기") }
        }
        Hint("${change.type}  ·  − 이전 내용   + 현재 내용", Modifier.padding(bottom = 12.dp))
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize()) {
                items(review.rows) { row ->
                    val bg = when (row.marker) {
                        "+" -> colors.primary.copy(alpha = .12f)
                        "-" -> colors.error.copy(alpha = .10f)
                        else -> colors.surface
                    }
                    Text(
                        "${if (row.index < 0) "" else row.index.toString().padStart(3)} ${row.marker} ${row.line}",
                        Modifier.fillMaxWidth().background(bg).padding(horizontal = 5.dp, vertical = 2.dp),
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp
                    )
                }
            }
        }
    }
    if (warn) PromptDialog("파일을 되돌릴까요?", if (change.previous == null) "파일 삭제" else "되돌리기",
        { warn = false }, { warn = false; restore() }, dangerous = true) {
        Text(change.relative, fontWeight = FontWeight.SemiBold)
        Text(if (change.previous == null) "기준점 이후에 추가한 파일이라 기기에서 삭제돼요."
            else "이 파일을 기준점의 버전으로 복원해요. 현재 내용은 사라져요.")
    }
}
