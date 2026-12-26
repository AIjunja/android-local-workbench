package dev.mobileworkbench.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun ProjectsScreen(selected: File?, onSelect: (File) -> Unit, onChat: (File) -> Unit, onCreate: () -> Unit) {
    val context = LocalContext.current
    val tasks = rememberTasks()
    val repo = tasks.repo
    val colors = MaterialTheme.colorScheme
    var list by remember { mutableStateOf<List<File>>(emptyList()) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var incoming by remember { mutableStateOf<Imported?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val date = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    fun reload() { list = repo.list() }
    LaunchedEffect(selected) { reload() }
    fun review(candidate: Imported) {
        incoming = candidate
        dialog = ""
    }

    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) tasks.run({ fromDocument(context, uri, false) }, ::review)
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) tasks.run({ folder(context, uri) }, ::review)
    }

    val filtered = list.filter { it.name.contains(query.trim(), true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onCreate, Modifier.weight(1f).heightIn(min = 50.dp),
                    shape = RoundedCornerShape(15.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("새 프로젝트", fontWeight = FontWeight.SemiBold)
                }
                FilledTonalButton({ dialog = "choose" }, Modifier.weight(1f).heightIn(min = 50.dp),
                    shape = RoundedCornerShape(15.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Icon(Icons.Rounded.FileDownload, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("가져오기")
                }
            }
            Spacer(Modifier.height(24.dp))
            if (list.size > 4) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("프로젝트 검색") },
                    shape = RoundedCornerShape(15.dp))
                Spacer(Modifier.height(18.dp))
            }
            if (list.isNotEmpty()) Hint("내 기기  ·  ${filtered.size}개")
            if (filtered.isEmpty()) {
                Spacer(Modifier.height(36.dp))
                Title(if (list.isEmpty()) "어떤 걸 만들어 볼까요?" else "검색 결과가 없어요")
                Spacer(Modifier.height(8.dp))
                Hint(if (list.isEmpty()) "빈 폴더에서 시작하거나 할 일 웹앱 예제를 열어보세요. 폴더와 ZIP, GitHub에서도 가져올 수 있어요."
                    else "검색어를 바꿔 보세요.")
            }
        }
        items(filtered, key = { it.name }) { dir ->
            val pinned = repo.favorite(dir)
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(dir) }.padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = colors.surfaceContainerLow, shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.size(43.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (dir == selected) Icons.Rounded.FolderOpen else Icons.Rounded.Folder, null,
                            tint = if (dir == selected) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.size(23.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(dir.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Hint(listOfNotNull("열어 둠".takeIf { dir == selected }, date.format(Date(dir.lastModified()))).joinToString("  ·  "))
                }
                IconButton(onClick = { onChat(dir) }) {
                    Icon(Icons.AutoMirrored.Rounded.Chat, "${dir.name} 채팅 열기", tint = colors.onSurfaceVariant, modifier = Modifier.size(21.dp))
                }
                IconButton(onClick = {
                    repo.toggleFavorite(dir)
                    // The order may not change after pinning the first project.
                    list = emptyList()
                    reload()
                }) {
                    Icon(if (pinned) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        if (pinned) "즐겨찾기 해제" else "즐겨찾기 추가", tint = if (pinned) colors.primary else colors.outline)
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
        }
    }

    if (dialog == "choose") ChoiceDialog("가져올 위치", { dialog = "" }) {
        ChoiceRow(Icons.Rounded.FolderOpen, "기기 폴더", "원본을 유지하고 복사해요.", { dialog = ""; tree.launch(null) })
        ChoiceRow(Icons.Rounded.FolderZip, "ZIP 파일", "최대 800개, 압축 해제 후 24MB", {
            dialog = ""
            zip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        })
        ChoiceRow(Icons.Rounded.Link, "GitHub", "공개 저장소의 현재 파일", { dialog = "github" })
    }
    if (dialog == "github") GitHubDialog(tasks, { dialog = "" }, ::review)
    if (incoming != null) {
        ProjectDialog(tasks, incoming, { dialog = ""; incoming = null }) { dir ->
            dialog = ""
            incoming = null
            reload()
            onSelect(dir)
        }
    }
    tasks.Feedback()
}

@Composable
internal fun ProjectDialog(tasks: Tasks, input: Imported?, close: () -> Unit, open: (File) -> Unit) {
    var name by rememberSaveable { mutableStateOf(input?.title?.take(56).orEmpty()) }
    var starter by rememberSaveable { mutableStateOf(false) }
    val filtered = remember(input) { input?.let { runCatching { it.projectFiles() } } }
    val entries = filtered?.getOrNull()
    PromptDialog(
        if (input == null) "새 프로젝트" else "프로젝트 가져오기",
        if (input == null) "만들기" else "복사하기", close, {
            val title = name
            val example = starter
            tasks.run({
                if (input == null) tasks.repo.create(title, example)
                else tasks.repo.importProject(title, requireNotNull(entries), input.source)
            }, open)
        }, active = name.isNotBlank() && (input == null || !entries.isNullOrEmpty())
    ) {
        OutlinedTextField(name, { name = it.take(56) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("프로젝트 이름") }, placeholder = { Text("나의 첫 웹앱") })
        if (input == null) {
            Text("시작 방식", fontWeight = FontWeight.SemiBold)
            SplitTabs(listOf("빈 폴더", "웹앱 예제"), if (starter) 1 else 0) { starter = it == 1 }
            Hint(if (starter) "바로 실행할 수 있는 할 일 체크리스트 예제를 만들어요. 새로고침하면 처음 상태로 돌아가요."
                else "여기서 파일을 만들거나 AI에게 작업을 요청할 수 있어요.")
        } else if (entries.isNullOrEmpty()) {
            Text(filtered?.exceptionOrNull()?.message ?: "안전 설정에 따라 복사할 수 있는 파일이 없어요.")
        } else {
            Text("파일 ${entries.size}개  ·  ${entries.values.sumOf { it.size } / 1024}KB", fontWeight = FontWeight.SemiBold)
            Text(entries.keys.take(5).joinToString("\n") +
                if (entries.size > 5) "\n외 ${entries.size - 5}개" else "", fontSize = 13.sp)
            Hint("인증 파일, .git, .claude, .mcp.json, 빌드 폴더 등 ${input.items.size - entries.size}개는 제외해요. CLAUDE.md는 .review.txt를 붙여 보관해요. 스킬은 스킬 화면에서 따로 검토해 주세요.")
            Hint("외부 코드는 실행하기 전에 확인해 주세요. 가져올 때는 실행하지 않아요.")
        }
    }
}
