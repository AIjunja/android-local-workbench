package dev.mobileworkbench.workspace

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File

internal class SkillForm(val draft: SkillDraft, val existing: InstalledSkill? = null) {
    var name by mutableStateOf(draft.name)
    var body by mutableStateOf(draft.body)
}
internal class SkillBuffer : ViewModel() {
    var global by mutableStateOf(false)
    var form by mutableStateOf<SkillForm?>(null)
}

@Composable
fun SkillsScreen(project: File, onChat: (String) -> Unit) {
    val context = LocalContext.current
    val tasks = rememberTasks()
    val store = remember(project) { tasks.repo.skills(project) }
    val buffer = viewModel<SkillBuffer>(key = "skills:${project.name}")
    var global by buffer::global
    var dialog by rememberSaveable { mutableStateOf("") }
    var form by buffer::form
    var candidates by remember { mutableStateOf<Imported?>(null) }
    var skills by remember(project) { mutableStateOf<List<InstalledSkill>>(emptyList()) }
    var drafts by remember(project) { mutableStateOf<List<String>>(emptyList()) }
    fun refresh() {
        tasks.run({ store.installed() to store.draftPaths() }) {
            skills = it.first
            drafts = it.second
        }
    }
    fun finish(message: String) {
        form = null
        refresh()
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    fun load(input: Imported, path: String) {
        tasks.run({ input.skill(path) }) { draft ->
            candidates = null
            form = SkillForm(draft)
        }
    }
    fun review(input: Imported) {
        val choices = input.skillPaths()
        when (choices.size) {
            0 -> tasks.error = "SKILL.md 파일이 없어요. 대소문자와 폴더 구성을 확인해 주세요."
            1 -> load(input, choices.single())
            else -> candidates = input
        }
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) tasks.run({ fromDocument(context, uri, true) }, ::review)
    }
    LaunchedEffect(project) { refresh() }
    val active = form
    val available = skills.filter { it.global == global }
    val colors = MaterialTheme.colorScheme
    if (active != null) {
        SkillEditor(active, global, close = { form = null }, save = { name, text ->
            tasks.run({ store.save(global, name, text, active.existing) }) {
                finish("/$name 스킬을 저장했어요.")
            }
        }, remove = {
            tasks.run({ store.remove(checkNotNull(active.existing)) }) { finish("스킬을 삭제했어요.") }
        }, onChat = onChat)
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 24.dp)) {
            item {
                SplitTabs(listOf("현재 프로젝트", "모든 프로젝트"), if (global) 1 else 0) { global = it == 1 }
                Spacer(Modifier.height(12.dp))
                Hint(if (global) "이 기기의 Mobile Workbench 프로젝트 전체에서 사용할 수 있어요."
                    else "${project.name} 안에서만 사용해요. 같은 이름의 공통 스킬보다 우선해요.")
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ form = SkillForm(SkillDraft("", "")) }, Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("새 스킬")
                    }
                    FilledTonalButton({ dialog = "import" }, Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Rounded.FileDownload, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("가져오기")
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (dev.mobileworkbench.BuildConfig.AGENT_LAB) ChoiceRow(Icons.Rounded.AutoAwesome, "AI와 스킬 만들기", "반복하는 일을 설명한 뒤 여기서 초안을 검토해요.", {
                    onChat("이 작업을 다음에도 쓸 수 있게 drafts/영문이름/SKILL.md에 실행 명령 없이 지시문만 작성해 줘.\n\n작업 내용은 ")
                })
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
                Spacer(Modifier.height(16.dp))
                if (drafts.isNotEmpty()) Hint("프로젝트에서 찾은 초안  ·  ${drafts.size}개")
            }
            items(drafts, key = { "draft:$it" }) { path ->
                ChoiceRow(Icons.AutoMirrored.Rounded.Article, path, "검토 후 지시문만 저장", onClick = {
                    tasks.run({ store.draft(path) }) { form = SkillForm(it) }
                })
            }
            item { Hint("저장한 스킬  ·  ${available.size}개", Modifier.padding(top = 8.dp)) }
            if (available.isEmpty() && !tasks.busy) item {
                Spacer(Modifier.height(16.dp))
                Text("반복하는 일을 저장해 보세요", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Spacer(Modifier.height(7.dp))
                Hint("자주 쓰는 검토 방법을 저장해 두고 작업할 때 다시 열어보세요.")
            }
            items(available, key = { it.name }) { item ->
                ChoiceRow(Icons.Rounded.Bolt, "/${item.name}",
                    if (item.reviewed) item.description else "내용 검토 필요",
                    onClick = { tasks.run({ store.read(item) }) { form = SkillForm(it, item) } }
                ) {
                    if (item.reviewed) TextButton(onClick = { onChat("/${item.name} ") }) { Text(if(dev.mobileworkbench.BuildConfig.AGENT_LAB) "채팅에 넣기" else "펼쳐 보기") }
                    else Text("검토", color = colors.primary)
                }
            }
        }
    }
    when (dialog) {
        "import" -> ChoiceDialog("스킬 가져오기", { dialog = "" }) {
            ChoiceRow(Icons.Rounded.FolderZip, "SKILL.md 또는 ZIP", "기기에서 선택", {
                dialog = ""
                zip.launch(arrayOf("*/*"))
            })
            ChoiceRow(Icons.Rounded.Link, "GitHub", "공개 저장소 또는 SKILL.md 주소", { dialog = "github" })
            Hint("내용을 검토하고 저장하기 전에는 설치되지 않아요. 외부 스크립트와 설정은 복사하지 않아요.")
        }
        "github" -> GitHubDialog(tasks, { dialog = "" }, ::review)
    }
    candidates?.let { archive ->
        ChoiceDialog("가져올 스킬 선택", { candidates = null }) {
            archive.skillPaths().forEach { path ->
                ChoiceRow(Icons.AutoMirrored.Rounded.Article, path, onClick = { load(archive, path) })
            }
        }
    }
    tasks.Feedback()
}

@Composable
private fun SkillEditor(
    form: SkillForm, global: Boolean, close: () -> Unit,
    save: (String, String) -> Unit, remove: () -> Unit, onChat: (String) -> Unit
) {
    val draft = form.draft
    val item = form.existing
    var name by form::name
    var text by form::body
    var dialog by remember { mutableStateOf("") }
    var checked by remember(name, text) { mutableStateOf(false) }
    var showRaw by remember { mutableStateOf(false) }
    val dirty = name != draft.name || text != draft.body
    val ready = name.isNotBlank() && text.isNotBlank() && (!draft.imported || checked)
    val colors = MaterialTheme.colorScheme
    fun leave() { if (dirty) dialog = "discard" else close() }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(::leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "스킬 목록으로") }
            Text(if (draft.imported) "스킬 검토" else if (item == null) "새 스킬" else "스킬 편집",
                Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (item != null) IconButton({ dialog = "delete" }) {
                Icon(Icons.Rounded.DeleteOutline, "스킬 삭제", tint = colors.error)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(if (global) "모든 프로젝트에서 사용" else "현재 프로젝트에서만 사용")
            OutlinedTextField(name, { name = it.take(64) }, Modifier.fillMaxWidth(), label = { Text("호출 이름") },
                placeholder = { Text("review") }, prefix = { Text("/") }, singleLine = true, readOnly = item != null,
                supportingText = { Text("영문 소문자로 시작해 소문자, 숫자, -를 사용해 주세요.") })
            if (draft.imported) {
                Text("적용하기 전에 확인하세요", fontWeight = FontWeight.SemiBold, color = colors.primary)
                Text("설정과 첨부 스크립트는 설치하지 않아요. 지시문이 파일 전송이나 권한 변경을 요구하지 않는지 확인하세요.",
                    fontSize = 14.sp, lineHeight = 21.sp)
                Hint("원본의 권한·실행 설정\n" + draft.requested.ifBlank { "선언을 찾지 못했어요." })
                Hint("함께 들어 있는 파일 ${draft.dependencies.size}개" +
                    if (draft.dependencies.isEmpty()) "" else "\n" + draft.dependencies.take(12).joinToString("\n"))
                TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "원본 접기" else "원본 전체 확인") }
                if (showRaw) SelectionContainer { Text(draft.raw, fontSize = 13.sp, lineHeight = 20.sp) }
            }
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), minLines = 6, maxLines = 13,
                label = { Text("지시문") }, placeholder = { Text("수정한 파일을 읽고 빠진 테스트가 있는지 알려줘.") }
            )
            Hint("저장한 지시문은 자동 실행되지 않아요. \$ARGUMENTS 자리에 추가 요청이 들어가요.")
            if (draft.imported) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, { checked = it })
                    Text("지시문을 검토했고 이 내용으로 저장할게요.", fontSize = 14.sp)
                }
            }
            if (item?.reviewed == true && !dirty) {
                TextButton(onClick = { onChat("/$name ") }) { Text(if(dev.mobileworkbench.BuildConfig.AGENT_LAB) "채팅에 /$name 넣기" else "지시문 펼쳐 보기") }
            }
            Spacer(Modifier.height(4.dp))
        }
        Button({ save(name.trim(), text) }, Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 48.dp),
            enabled = ready, shape = RoundedCornerShape(14.dp)) { Text(if (draft.imported) "검토한 지시문 저장" else "스킬 저장") }
    }
    when (dialog) {
        "delete" -> PromptDialog("스킬을 삭제할까요?", "삭제", { dialog = "" }, { dialog = ""; remove() }, dangerous = true) {
            Text("/$name 의 SKILL.md 파일을 삭제해요. 되돌릴 수 없어요.")
        }
        "discard" -> PromptDialog("편집을 그만할까요?", "그만하기", { dialog = "" }, close, dangerous = true) {
            Text("저장하지 않은 내용은 사라져요.")
        }
    }
}
