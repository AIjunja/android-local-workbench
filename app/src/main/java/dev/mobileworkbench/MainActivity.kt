package dev.mobileworkbench

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import dev.mobileworkbench.engine.*
import dev.mobileworkbench.extra.*
import dev.mobileworkbench.workspace.*
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm by viewModels<PocketModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) vm.receive(intent)
        setContent {
            val dark = when (vm.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            val view = LocalView.current
            SideEffect {
                val bars = WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            MaterialTheme(colorScheme = if (dark) Night else Day) {
                PocketShell(vm)
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); vm.receive(intent) }
    override fun onResume() { super.onResume(); vm.appVisible = true; vm.refresh(); vm.lastSetupTime = System.currentTimeMillis() }
    override fun onPause() { vm.appVisible = false; vm.answer(false); super.onPause() }
}
private val Day = lightColorScheme(
    primary = Color(0xFF2065ED), onPrimary = Color.White, primaryContainer = Color(0xFFEAF2FF),
    onPrimaryContainer = Color(0xFF154FC0), secondary = Color(0xFF445D82),
    secondaryContainer = Color(0xFFE9F1FF), onSecondaryContainer = Color(0xFF174899),
    background = Color.White, surface = Color.White, onBackground = Color(0xFF172136),
    onSurface = Color(0xFF172136), onSurfaceVariant = Color(0xFF657185), surfaceVariant = Color(0xFFF0F3F8),
    surfaceContainer = Color(0xFFF1F4F8), surfaceContainerLow = Color(0xFFF5F7FA),
    surfaceContainerHigh = Color(0xFFEDF1F7), surfaceContainerHighest = Color(0xFFEAF0F7),
    outline = Color(0xFF7A879D), outlineVariant = Color(0xFFE1E6ED), error = Color(0xFFBD3042)
)
private val Night = darkColorScheme(
    primary = Color(0xFF90B9FF), onPrimary = Color(0xFF082C61), primaryContainer = Color(0xFF1B345B),
    onPrimaryContainer = Color(0xFFC2D9FF), secondary = Color(0xFFB0C8EC),
    secondaryContainer = Color(0xFF233958), onSecondaryContainer = Color(0xFFCCDEFF),
    background = Color(0xFF10141B), surface = Color(0xFF10141B), onBackground = Color(0xFFF1F5FF),
    onSurface = Color(0xFFF1F5FF), onSurfaceVariant = Color(0xFFA7B2C5), surfaceVariant = Color(0xFF232C38),
    surfaceContainerLow = Color(0xFF191F2A), surfaceContainer = Color(0xFF202834),
    surfaceContainerHigh = Color(0xFF232D3D), surfaceContainerHighest = Color(0xFF293648),
    outline = Color(0xFF8694A9), outlineVariant = Color(0xFF303C50)
)
val palette: ColorScheme @Composable get() = MaterialTheme.colorScheme
private val nav = listOf(Page.HOME to Icons.Rounded.Home,Page.PROJECTS to Icons.Rounded.Folder,
    Page.CHAT to Icons.Rounded.Forum,Page.AUTOMATION to Icons.Rounded.Schedule,Page.SETTINGS to Icons.Rounded.Settings)

@Composable
fun Mark(size: Int = 32) {
    Image(painterResource(R.drawable.pocket_mark),null,Modifier.size(size.dp).clip(RoundedCornerShape((size * .29f).dp)))
}

@Composable
fun RoundAction(icon: ImageVector, label: String, tint: Color = palette.onSurface, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = tint, modifier = Modifier.size(23.dp)) }
}

@Composable
fun TaskRow(icon: ImageVector, title: String, note: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Icon(icon, null, tint = palette.secondary, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f)) {
            Text(title,fontSize = 16.sp,fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!note.isNullOrBlank()) Text(note,fontSize = 13.sp,color = palette.onSurfaceVariant, lineHeight = 19.sp,maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null, tint = palette.outline,modifier = Modifier.size(20.dp))
    }
}

@Composable
fun Section(label: String, more: String? = null, click: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp,end = 12.dp,top = 17.dp,bottom = 4.dp)
        .heightIn(min=36.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize=19.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
        if (more != null) TextButton(click) { Text(more,color=palette.onSurfaceVariant) }
    }
}

@Composable
fun Info(text: String, warn: Boolean = false, modifier: Modifier = Modifier) {
    Text(text,color = if(warn) palette.error else palette.onSurfaceVariant, fontSize=14.sp,
        lineHeight = 21.sp,modifier=modifier.padding(horizontal=20.dp,vertical=5.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PocketShell(vm: PocketModel) {
    val p = vm.page
    val selection = vm.selected
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val snackbar = remember { SnackbarHostState() }
    val immersive = vm.previewExpanded && p == Page.PREVIEW
    val tabs = p in nav.map { it.first }
    val keyboard = WindowInsets.isImeVisible
    BackHandler(vm.canBack) { vm.back() }
    LaunchedEffect(vm.notice) {
        vm.notice?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Short); vm.notice = null }
    }
    Scaffold(contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.fillMaxSize().background(palette.background).safeDrawingPadding().imePadding(),
        topBar = {
            if (!immersive) Column {
                Row(Modifier.fillMaxWidth().height(57.dp).padding(end = 5.dp),verticalAlignment=Alignment.CenterVertically) {
                    if (!tabs && (p != Page.SETUP || vm.hasStarted)) {
                        RoundAction(Icons.AutoMirrored.Rounded.ArrowBack,"뒤로") { dispatcher?.onBackPressed() }
                    } else {
                        Spacer(Modifier.width(20.dp))
                        if (p == Page.HOME || p == Page.SETUP) { Mark(29); Spacer(Modifier.width(9.dp)) }
                    }
                    Text(when (p) {
                        Page.FILES -> selection?.name ?: "파일"
                        Page.SETUP -> "Mobile Workbench"
                        Page.CHAT -> if (BuildConfig.AGENT_LAB) vm.current?.title ?: "새 대화" else "작업 도구"
                        else -> p.label
                    },fontSize = if (p == Page.HOME || p == Page.SETUP) 20.sp else 19.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1,overflow = TextOverflow.Ellipsis, modifier=Modifier.weight(1f))
                    when(p) {
                        Page.HOME -> RoundAction(Icons.Rounded.Add,"프로젝트 만들기") { vm.showCreate = true }
                        Page.FILES -> {
                            RoundAction(Icons.Rounded.Code,"개발 도구") { vm.go(Page.RUNTIME) }
                        }
                        Page.CHAT -> if (BuildConfig.AGENT_LAB) {
                            RoundAction(Icons.Rounded.History,"대화 기록") { vm.go(Page.HISTORY) }
                            RoundAction(Icons.Rounded.Add,"새 대화") { vm.chat(fresh = true) }
                        }
                        Page.SETUP -> if (!vm.hasStarted) TextButton({ vm.start() }) { Text("나중에") }
                        Page.PREVIEW -> RoundAction(Icons.Rounded.Fullscreen,"전체 화면") { vm.previewExpanded = true }
                        else -> Unit
                    }
                }
                if (vm.running != null || vm.preview != null || vm.devUrl != null) {
                    Row(Modifier.fillMaxWidth().background(palette.primaryContainer).padding(start=18.dp, end=6.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        if (vm.running != null) CircularProgressIndicator(Modifier.size(14.dp),strokeWidth=2.dp)
                        else Icon(Icons.Rounded.Public,null, Modifier.size(17.dp),tint=palette.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(if(vm.running != null) vm.status else (vm.serving?.caption() ?: "이 기기에서 미리보기")+" 실행 중",fontSize=13.sp,
                            maxLines=2, overflow=TextOverflow.Ellipsis, color=palette.onPrimaryContainer,
                            modifier=Modifier.weight(1f).clickable {
                                when {
                                    vm.preview != null || vm.devUrl != null -> vm.openPreview()
                                    vm.running == EngineKind.CHAT -> vm.go(Page.CHAT)
                                    else -> vm.go(Page.RUNTIME)
                                }
                            })
                        TextButton({vm.stop()}) { Text("전체 중단", color=palette.error, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        },
        bottomBar = {
            if (tabs && !keyboard) {
                Column {
                    HorizontalDivider(color = palette.outlineVariant.copy(alpha = .65f))
                    Row(Modifier.fillMaxWidth().height(65.dp).padding(horizontal=4.dp)) {
                        nav.forEach { (item,icon) ->
                            val tint = if (item == p) palette.primary else palette.onSurfaceVariant
                            Column(Modifier.weight(1f).fillMaxHeight().clickable { vm.go(item,true) },
                                horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
                                Icon(icon, null, Modifier.size(24.dp), tint)
                                Spacer(Modifier.height(3.dp))
                                Text(if(item==Page.HOME)"홈" else item.label, fontSize=11.sp, lineHeight=14.sp, color=tint,
                                    fontWeight=if (p == item) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }) { padding ->
        val arrival = remember(p) { Animatable(.55f) }
        LaunchedEffect(p) { arrival.animateTo(1f, tween(155)) }
        Box(Modifier.fillMaxSize().padding(padding).graphicsLayer {
            alpha = arrival.value
            translationY = (1 - arrival.value) * 12.dp.toPx()
        }) {
            if(!vm.ready) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else key(p) {
                when(p) {
                    Page.HOME -> Home(vm)
                    Page.PROJECTS -> ProjectsScreen(selection,vm::openProject,{ vm.refresh(); vm.chat(it) }) { vm.showCreate=true }
                    Page.FILES -> if (selection != null) FilesScreen(selection,{ vm.chat(prompt=it) },{vm.openPreview()}) {
                        vm.go(Page.RUNTIME)
                        vm.execute(EngineRequest(if (it.endsWith(".py",true)) EngineKind.PYTHON else EngineKind.NODE, selection,it))
                    } else NoProject(vm)
                    Page.CHAT -> if(selection==null) NoProject(vm) else if (BuildConfig.AGENT_LAB) Chat(vm,selection) else LocalActions(vm,selection)
                    Page.PREVIEW -> PreviewScreen(vm)
                    Page.AUTOMATION -> AutomationScreen(selection) { vm.chat(prompt = it) }
                    Page.SETTINGS -> Settings(vm)
                    Page.SETUP -> Setup(vm)
                    Page.SKILLS -> if(selection!=null) SkillsScreen(selection) { vm.chat(prompt = it) } else NoProject(vm)
                    Page.PHONE -> PhoneScreen(vm.phoneQuery) { dir -> vm.refresh(); vm.openProject(dir) }
                    Page.MCP -> McpScreen()
                    Page.RUNTIME -> RuntimeTools(vm)
                    Page.HISTORY -> History(vm)
                    Page.AUDIT -> Audit(vm)
                }
            }
        }
    }
    if (vm.showCreate) CreateDialog(vm)
    vm.question?.let { pending ->
        AlertDialog(onDismissRequest = {vm.answer(false)}, title={Text(pending.detail.tool)},
            text = { SelectionContainer {
                Text(EnginePrivacy.mask(pending.detail.detail), fontSize=14.sp, lineHeight=21.sp,
                    modifier=Modifier.fillMaxWidth().heightIn(max=375.dp).verticalScroll(rememberScrollState()))
            } },
            confirmButton={ Button({ vm.answer(true) }) { Text("한 번만 허용") } },
            dismissButton={ TextButton({ vm.answer(false) }) { Text("거절") } },
            properties=DialogProperties(dismissOnClickOutside=false))
    }
    ToolApprovalHost()
}
