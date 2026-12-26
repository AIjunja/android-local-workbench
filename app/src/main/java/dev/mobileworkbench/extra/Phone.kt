package dev.mobileworkbench.extra

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import androidx.activity.ComponentActivity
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
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.ArrayDeque

private val packages = listOf("com.sec.android.app.popupcalculator", "com.google.android.calculator", "com.android.calculator2")

@Suppress("DEPRECATION")
private fun Context.calculator(): Intent? = packages.firstNotNullOfOrNull { pkg ->
    runCatching {
        val info = packageManager.getApplicationInfo(pkg, 0)
        val system = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        if ((info.flags and system) == 0 || !info.enabled) return@runCatching null
        packageManager.getLaunchIntentForPackage(pkg)?.takeIf { it.component?.packageName == pkg }
    }.getOrNull()
}

internal fun Activity.ready() = !isFinishing && !isDestroyed &&
    (this as? ComponentActivity)?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
    !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
    getSystemService(PowerManager::class.java).isInteractive

internal object Phone {
    val service = MutableStateFlow<PhoneService?>(null)
    val allowed = MutableStateFlow(false)
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow("계산할 숫자를 입력하고 실행해 보세요.")
    @Volatile private var current: Job? = null

    fun stop() {
        current?.cancel()
    }

    fun disable() {
        allowed.value = false
        stop()
    }

    suspend fun multiply(activity: Activity, sum: Sum): Boolean = withContext(Dispatchers.Main.immediate) {
        val service = service.value
        val launch = activity.calculator()
        if (busy.value || !allowed.value || service == null || launch == null || !activity.ready()) {
            message.value = "화면 잠금, 계산기 설치 상태와 접근성 권한을 확인해 주세요."
            return@withContext false
        }
        current = coroutineContext.job
        busy.value = true
        try {
            activity.startActivity(launch)
            val ok = withTimeoutOrNull(16000) { service.runKeys(launch.component!!.packageName, sum) } ?: false
            message.value = if (ok) "계산기 화면에서 " + sum.label + " = " + sum.result + " 확인 완료"
            else "결과를 확인하지 못해 멈췄어요. 계산기 화면의 숫자를 확인해 주세요."
            ok
        } catch (cancelled: CancellationException) {
            message.value = "휴대폰 제어를 중단했어요."
            throw cancelled
        } catch (_: Exception) {
            message.value = "계산기 화면을 안전하게 제어할 수 없어 멈췄어요."
            false
        } finally {
            current = null
            busy.value = false
        }
    }
}

class PhoneService : AccessibilityService() {
    override fun onServiceConnected() { Phone.service.value = this }
    // Deliberately ignore events. The only read path is a confirmed, bounded calculator transaction.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Phone.stop()
    override fun onDestroy() {
        if (Phone.service.value === this) {
            Phone.disable()
            Phone.service.value = null
        }
        super.onDestroy()
    }

    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        getSystemService(PowerManager::class.java).isInteractive && Phone.allowed.value && Phone.service.value === this

    private fun find(root: AccessibilityNodeInfo, pkg: String, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var remaining = 180
        while (queue.isNotEmpty() && remaining-- > 0) {
            val item = queue.removeFirst()
            if (item.packageName?.toString() != pkg || item.isPassword || !item.isVisibleToUser ||
                (Build.VERSION.SDK_INT >= 34 && item.isAccessibilityDataSensitive)) continue
            if (match(item)) return item
            for (i in 0 until item.childCount.coerceAtMost(80)) item.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    internal suspend fun runKeys(pkg: String, sum: Sum): Boolean {
        require(pkg in packages)
        val wm = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        val stop = Button(this).apply {
            text = "제어 중단"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            setPadding((14 * density).toInt(), 0, (14 * density).toInt(), 0)
            background = GradientDrawable().apply {
                cornerRadius = 28 * density
                setColor(0xffab213b.toInt())
            }
            setOnClickListener { Phone.stop() }
        }
        var visible = false
        val keys = sum.keys
        try {
            var tries = 0
            while (unlocked() && rootInActiveWindow?.packageName?.toString() != pkg && tries++ < 28) delay(140)
            if (!unlocked() || rootInActiveWindow?.packageName?.toString() != pkg) return false
            wm.addView(stop, WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, (50 * density).toInt(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = (8 * density).toInt() })
            visible = true
            delay(450)
            for ((index, key) in keys.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (!unlocked()) return false
                val root = rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg } ?: return false
                val target = find(root, pkg) { node ->
                    node.isEnabled && node.isClickable &&
                        (isCalculatorKey(key, node.text?.toString().orEmpty(), node.viewIdResourceName.orEmpty()) ||
                         isCalculatorKey(key, node.contentDescription?.toString().orEmpty(), ""))
                } ?: return false
                if (!unlocked() || target.windowId != rootInActiveWindow?.windowId || !target.refresh() ||
                    target.packageName?.toString() != pkg || target.isPassword || !target.isVisibleToUser) return false
                val progress = String.format(java.util.Locale.KOREA, "계산 중 %d/%d  ·  중단", index + 1, keys.size)
                stop.text = progress
                Phone.message.value = progress
                if (!target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false
                delay(280)
            }
            repeat(8) {
                if (!unlocked()) return false
                val root = rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg } ?: return false
                val found = find(root, pkg) { node ->
                    val id = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
                    val display = listOf("result", "formula", "display", "edit", "expression", "answer")
                        .any { id.contains(it) }
                    display && calculatorResult(node.text?.toString().orEmpty(), sum.result)
                }
                if (found != null) return true
                delay(180)
            }
            return false
        } finally {
            if (visible) runCatching { wm.removeViewImmediate(stop) }
        }
    }
}

@Composable
fun PhoneScreen(prompt: String, onImported: (java.io.File) -> Unit = {}) {
    val ctx = LocalContext.current
    val activity = ctx.activity()
    val scope = rememberCoroutineScope()
    val service by Phone.service.collectAsState()
    val allowed by Phone.allowed.collectAsState()
    val message by Phone.message.collectAsState()
    val running by Phone.busy.collectAsState()
    val initial = remember(prompt) { Sum.from(prompt) }
    var left by remember(prompt) { mutableStateOf(initial?.left?.toString() ?: if (prompt.isBlank()) "123" else "") }
    var right by remember(prompt) { mutableStateOf(initial?.right?.toString() ?: if (prompt.isBlank()) "456" else "") }
    val sum = if (left.isNotEmpty() && right.isNotEmpty()) Sum(left.toInt(), right.toInt()) else null
    var request by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Sum?>(null) }
    val installed = ctx.calculator() != null
    val organizeFirst = prompt.contains("다운로드") && prompt.contains("정리")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (organizeFirst) {
            OrganizeFiles(onImported)
            HorizontalDivider()
        }
        Setting("이용 중에만 휴대폰 제어 허용", allowed) { if (it) request = true else Phone.disable() }
        Explanation("승인한 계산식 한 건만 처리해요. 다른 앱을 조작하거나 화면을 저장하지 않아요.")
        if (allowed || service != null) {
            StatusLine(if (service != null) "접근성 서비스 연결됨" else "접근성 권한이 필요해요", Icons.Rounded.AccessibilityNew)
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { Phone.message.value = "설정에서 접근성 → 설치된 앱을 열어 주세요." }
            }, enabled = !running) { Text(if (service != null) "시스템에서 권한 관리" else "접근성 설정 열기") }
            if (service == null) Explanation("설치된 앱에서 ‘Mobile Workbench 계산기 제어’를 선택하세요. 기기 정책상 지원되지 않을 수도 있어요.")
        }
        HorizontalDivider()
        SectionTitle("계산기에서 곱하기")
        if (!installed) Explanation("이 기기에서 지원되는 기본 계산기를 찾지 못했어요. 삼성·Google·Android 기본 계산기를 지원해요.")
        if (!organizeFirst && initial == null && prompt.isNotBlank()) Explanation("‘123 곱하기 456’ 형식만 지원해요. 숫자를 직접 입력해 주세요.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(left, { left = it.filter { ch -> ch in '0'..'9' }.take(6) }, Modifier.weight(1f),
                label = { Text("첫 번째 수") }, singleLine = true, keyboardOptions = keyboard)
            Text("×", fontSize = 22.sp, fontWeight = FontWeight.Medium)
            OutlinedTextField(right, { right = it.filter { ch -> ch in '0'..'9' }.take(6) }, Modifier.weight(1f),
                label = { Text("두 번째 수") }, singleLine = true, keyboardOptions = keyboard)
        }
        if (running) ActionButton("지금 중단") { Phone.stop() }
        else ActionButton("계산식 확인", allowed && service != null && installed && sum != null && activity != null) { confirm = sum }
        Explanation(message)
        if (!organizeFirst) {
            HorizontalDivider()
            OrganizeFiles(onImported)
        }
        Spacer(Modifier.height(24.dp))
    }
    if (request) Decision("휴대폰 제어를 허용할까요?",
        "다음 단계에서 Android 접근성 권한을 요청합니다. 승인한 작업 동안 기본 계산기의 버튼 이름과 숫자만 읽고 해당 버튼을 누릅니다.\n\n화면 캡처와 입력 내용은 수집·저장·공유하지 않습니다. MCP 호출은 별도 동의한 경우에만 숫자 결과를 전달합니다. 제어 중에는 계산기 상단의 중단 버튼으로 즉시 취소할 수 있어요.",
        "동의하고 켜기", { request = false }) { Phone.allowed.value = true; request = false }
    confirm?.let { task ->
        Decision("계산기를 실행할까요?", "현재 입력한 식을 지우고 " + task.label + " 을 입력해요. 다른 화면으로 이동하면 작업이 중단돼요.",
            "한 번 실행", { confirm = null }) {
            confirm = null
            if (activity != null) scope.launch { Phone.multiply(activity, task) }
        }
    }
}
