package dev.mobileworkbench.extra

import android.Manifest
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.mobileworkbench.workspace.Workspaces
import java.io.File

@Composable
fun AutomationScreen(project: File?, onChat: (String) -> Unit) {
    val ctx = LocalContext.current
    var plans by remember { mutableStateOf(Plans.list(ctx)) }
    var create by remember(project) { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Plan?>(null) }
    var alert by remember { mutableStateOf("") }
    var openSkill by remember(project) { mutableStateOf<Plan?>(null) }
    var resume by remember { mutableStateOf<Plan?>(null) }
    var skills by remember(project) { mutableStateOf<List<String>>(emptyList()) }
    val manager = ctx.getSystemService(NotificationManager::class.java)
    var notified by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notified = it }
    LaunchedEffect(project) {
        if (project != null) skills = withContext(Dispatchers.IO) {
            runCatching { Workspaces(ctx).skillNames(project) }.getOrDefault(emptyList())
        }
    }
    DisposableEffect(ctx) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> plans = Plans.list(ctx) }
        Plans.prefs(ctx).registerOnSharedPreferenceChangeListener(listener)
        onDispose { Plans.prefs(ctx).unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun schedule(p: Plan) {
        alert = ""
        runCatching { Plans.schedule(ctx, p) }.onFailure { alert = "예약을 시작하지 못했어요. 작업을 다시 확인하세요." }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StatusLine(project?.name ?: "먼저 프로젝트를 선택하세요.", Icons.Rounded.FolderOpen)
        ActionButton("새 자동화", project != null && plans.size < 30) { create = true }
        if (plans.size >= 30) Explanation("작업은 최대 30개까지 등록할 수 있어요.")
        if (!notified) {
            Explanation("알림이 꺼져 있어요. 실행 결과는 이 화면에 남아요.")
            if (Build.VERSION.SDK_INT >= 33)
                TextButton({ notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("결과 알림 허용") }
        }
        if (alert.isNotEmpty()) Text(alert, color = MaterialTheme.colorScheme.error)
        if (plans.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            SectionTitle("반복하는 일을 예약하세요")
            Explanation("예를 들어 충전할 때 바뀐 파일 수를 확인하거나, 30분마다 스킬을 실행할 시간이라고 알려줄 수 있어요.")
        }
        plans.sortedWith(compareByDescending<Plan> { it.project == project?.name }.thenByDescending { it.active }).forEach { p ->
            key(p.id) {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.label, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp)
                        Explanation(p.project + " · " + p.schedule)
                    }
                    IconButton({ remove = p }) { Icon(Icons.Rounded.DeleteOutline, "예약 삭제") }
                }
                val status = when {
                    p.done -> if (p.lastSuccess) "완료" else "실패"
                    p.paused -> "일시정지"
                    else -> "예약 중"
                }
                val conditions = listOfNotNull(if (p.battery) "배터리 부족 시 대기" else null,
                    if (p.network) "무제한 데이터 연결" else null).joinToString(" · ")
                Text(status + "  " + p.count + " / " + p.limit + "회",
                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
                if (conditions.isNotBlank()) Explanation(conditions)
                if (p.history.isNotEmpty()) Explanation(p.history.joinToString("\n"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.active) OutlinedButton({ Plans.pause(ctx, p) }) { Text("일시정지") }
                    else OutlinedButton({ resume = p }) { Text(if (p.paused) "재개" else if (p.lastSuccess) "다시 예약" else "재시도") }
                    if (p.skill.isNotEmpty() && p.lastSuccess && p.project == project?.name && p.skill in skills) {
                        Button({ openSkill = p }) { Text("스킬 확인") }
                    }
                }
            }
        }
        Explanation("Android가 실행 시점을 조정할 수 있어요. 이 화면의 예약은 파일을 바꾸거나 AI를 자동 호출하지 않아요.")
        Spacer(Modifier.height(24.dp))
    }
    if (create && project != null) CreatePlan(project.name, skills, { create = false }) {
        create = false
        schedule(it)
    }
    remove?.let { p ->
        Decision("예약을 삭제할까요?", p.project + " · " + p.label + "\n실행 기록도 함께 삭제돼요.", "삭제", { remove = null }) {
            Plans.remove(ctx, p)
            remove = null
        }
    }
    resume?.let { p ->
        Decision(if (p.done) "같은 조건으로 다시 예약할까요?" else "예약을 재개할까요?",
            p.project + " · " + p.label + "\n" + p.schedule + " · " + (if (p.done) p.limit else p.limit - p.count) + "회",
            "예약", { resume = null }) { resume = null; schedule(p) }
    }
    openSkill?.let { p ->
        Decision("스킬을 검토할까요?", p.project + " · /" + p.skill + "\n확인한 스킬 지시문을 열어요.",
            "열기", { openSkill = null }) {
            openSkill = null
            onChat("/" + p.skill)
        }
    }
}

@Composable
private fun CreatePlan(project: String, skills: List<String>, close: () -> Unit, submit: (Plan) -> Unit) {
    var trigger by remember { mutableStateOf(Trigger.DELAY) }
    var delay by remember { mutableStateOf("0") }
    var every by remember { mutableStateOf("30") }
    var limit by remember { mutableStateOf("3") }
    var battery by remember { mutableStateOf(true) }
    var network by remember { mutableStateOf(false) }
    var skill by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val minutes = when (trigger) {
        Trigger.DELAY -> delay.toIntOrNull()
        Trigger.INTERVAL -> every.toIntOrNull()
        Trigger.CHARGING -> 0
    } ?: -1
    val times = if (trigger == Trigger.INTERVAL) limit.toIntOrNull() ?: -1 else 1
    val min = if (trigger == Trigger.INTERVAL) 15 else 0
    val valid = minutes in min..10080 && times in 1..100
    Editor("새 자동화", close) {
        Explanation(project)
        Box {
            OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) {
                Text(if (skill.isBlank()) "변경 파일 확인" else "/$skill 알림")
                Icon(Icons.Rounded.ArrowDropDown, null)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem({ Text("변경 파일 확인") }, { skill = ""; menu = false })
                skills.forEach { name ->
                    DropdownMenuItem({ Text("/$name 실행 알림") }, { skill = name; menu = false })
                }
            }
        }
        Explanation(if (skill.isBlank()) "기준점과 현재 프로젝트를 비교해 바뀐 파일 수를 알려드려요."
            else "검토한 스킬이 있는지 확인 후 알려드려요. 지시문은 직접 열어 검토하세요.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Trigger.entries.forEach { value ->
                FilterChip(trigger == value, { trigger = value }, label = { Text(value.label) })
            }
        }
        val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
        if (trigger == Trigger.INTERVAL) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(every, { every = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true,
                    label = { Text("간격(분)") }, keyboardOptions = keyboard)
                OutlinedTextField(limit, { limit = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), singleLine = true,
                    label = { Text("횟수") }, keyboardOptions = keyboard)
            }
            Explanation("15~10080분 간격으로 최대 100회 실행해요. 실패도 횟수에 포함돼요.")
        } else if (trigger == Trigger.DELAY) {
            OutlinedTextField(delay, { delay = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("몇 분 뒤에 실행할까요?") }, keyboardOptions = keyboard)
            Explanation("0분은 가능한 즉시 실행해요. 최대 10080분까지 설정할 수 있어요.")
        } else Explanation("충전기에 연결하면 한 번 실행해요. 이미 충전 중이면 바로 시작할 수 있어요.")
        Setting("배터리 부족 시 대기", battery) { battery = it }
        Setting("데이터 요금 없는 연결에서만", network) { network = it }
        ActionButton("예약하기", valid) { submit(Plan(project, skill, trigger, minutes, times, battery, network)) }
    }
}
