package dev.mobileworkbench

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mobileworkbench.engine.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

internal fun stamp(time:Long):String = SimpleDateFormat("M월 d일  HH:mm",Locale.KOREAN).format(time)

@Composable
fun FullButton(title:String, enabled:Boolean=true, click:()->Unit) {
    Button(click,enabled=enabled,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()
        .padding(horizontal=20.dp,vertical=6.dp).heightIn(min=53.dp)) {
        Text(title,fontSize=16.sp,fontWeight=FontWeight.Bold)
    }
}
@Composable
private fun Heading(title:String, subtitle:String) {
    Text(title, fontWeight=FontWeight.Bold,fontSize=26.sp, lineHeight=34.sp,letterSpacing=(-.6).sp,
        modifier=Modifier.padding(start=20.dp,end=20.dp,top=17.dp,bottom=4.dp))
    Info(subtitle)
}
@Composable
private fun Recent(vm:PocketModel, chat:Conversation) {
    Row(Modifier.fillMaxWidth().clickable { vm.resume(chat) }.padding(horizontal=20.dp,vertical=11.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Rounded.ChatBubbleOutline,null,Modifier.size(20.dp),tint=palette.outline)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(chat.title,fontSize=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(chat.project+"   "+stamp(chat.updated),fontSize=12.sp,color=palette.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(chat.state,fontSize=12.sp,color=if(chat.state=="완료") palette.primary else palette.onSurfaceVariant)
    }
}
@Composable
fun Home(vm:PocketModel) {
    val dir = vm.selected
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=26.dp)) {
        item {
            if(dir == null) {
                Heading("첫 프로젝트를 시작해요","새 폴더를 만들거나 예제 웹앱을 바로 실행해 보세요.")
                Spacer(Modifier.height(9.dp))
                FullButton("프로젝트 만들기") { vm.showCreate=true }
                TaskRow(Icons.Rounded.DriveFolderUpload,"기존 프로젝트 가져오기","폴더, ZIP, GitHub 공개 저장소") { vm.go(Page.PROJECTS,true) }
            } else {
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=9.dp,top=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("현재 프로젝트",fontSize=13.sp,color=palette.onSurfaceVariant)
                        Text(dir.name,fontWeight=FontWeight.Bold,fontSize=27.sp,lineHeight=34.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    RoundAction(Icons.Rounded.UnfoldMore,"프로젝트 전환") { vm.go(Page.PROJECTS,true) }
                }
                Spacer(Modifier.height(10.dp))
                if (BuildConfig.AGENT_LAB) FullButton("새 대화 시작") { vm.chat(fresh=true) }
                else FullButton("프로젝트 열기") { vm.openProject(dir) }
                Row(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=6.dp)) {
                    listOf(Triple(Icons.Rounded.FolderOpen,"파일",Page.FILES),
                        Triple(Icons.Rounded.PlayArrow,"미리보기",Page.PREVIEW),
                        Triple(Icons.Rounded.Code,"개발 도구",Page.RUNTIME)).forEach { (icon,label,dest) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                            if(dest==Page.PREVIEW) vm.openPreview() else vm.go(dest)
                        }.padding(vertical=10.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                            Icon(icon,null,Modifier.size(25.dp),palette.primary)
                            Spacer(Modifier.height(5.dp)); Text(label,fontSize=13.sp,fontWeight=FontWeight.Medium)
                        }
                    }
                }
            }
            if(BuildConfig.AGENT_LAB && !vm.signedIn) {
                Row(Modifier.padding(horizontal=20.dp,vertical=9.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceContainerLow).clickable { vm.go(Page.SETUP) }
                    .padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                    Icon(Icons.Rounded.Link,null,Modifier.size(22.dp),palette.primary)
                    Column(Modifier.weight(1f)) {
                        Text(if(vm.cliReady) "로그인 상태 확인" else "Claude Code 연결하기",fontSize=15.sp,fontWeight=FontWeight.Bold)
                        Text("내 구독으로 이 기기에서 작업해요.",color=palette.onSurfaceVariant,fontSize=13.sp,lineHeight=19.sp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward,null,Modifier.size(19.dp),palette.primary)
                }
            }
            if (BuildConfig.AGENT_LAB) {
                Section("최근 대화","전체 보기") {vm.go(Page.HISTORY)}
                if(vm.chats.isEmpty()) Info("프로젝트에서 시작한 대화가 여기에 남아요.")
            } else if (!vm.runtimeReady) {
                TaskRow(Icons.Rounded.InstallMobile,"이 기기에서 코드 실행하기","Termux로 Python, Node.js, Git 준비") {vm.go(Page.SETUP)}
            }
        }
        items(vm.chats.take(3),key={it.id}) { Recent(vm,it) }
        if(vm.projects.isNotEmpty()) {
            item { Section("프로젝트","모두 보기") { vm.go(Page.PROJECTS,true) } }
            items(vm.projects.take(4)) { root ->
                TaskRow(if(vm.work.favorite(root)) Icons.Rounded.Star else Icons.Rounded.Folder,root.name,
                    if(root==dir) "선택한 프로젝트" else stamp(root.lastModified())) {vm.openProject(root)}
            }
        }
        item {
            Section("작업 내역","실행 기록") { vm.go(Page.AUDIT) }
            if(vm.records.isEmpty()) Info("코드 실행과 승인 내역을 기기에 기록해요.")
            vm.records.take(2).forEach { TaskRow(Icons.Rounded.History,it.title,it.detail) {vm.go(Page.AUDIT)} }
        }
    }
}

@Composable
fun CreateDialog(vm:PocketModel) {
    var sample by remember { mutableStateOf(Template.WEB) }
    fun suggest(kind:Template):String = generateSequence(1){ it+1 }.map { if(it==1)kind.nameHint else kind.nameHint+" "+it }
        .first { candidate -> vm.projects.none { it.name == candidate } }
    var name by remember { mutableStateOf(suggest(sample)) }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest={if(!creating) vm.showCreate=false},title={Text("새 프로젝트")},text={
        Column {
            OutlinedTextField(name,{name=it.take(56); error=null},label={Text("프로젝트 이름")},singleLine=true,
                shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Template.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    pair.forEach { choice ->
                        FilterChip(selected=sample==choice,onClick={
                            if (name.isBlank() || name==suggest(sample)) name=suggest(choice)
                            sample=choice
                        },label={Text(choice.label)}, modifier=Modifier.weight(1f),
                            leadingIcon=if (sample==choice) {{Icon(Icons.Rounded.Check,null,Modifier.size(16.dp))}} else null)
                    }
                }
            }
            Text(sample.hint,fontSize=13.sp,lineHeight=20.sp,color=palette.onSurfaceVariant)
            error?.let { Text(it,color=palette.error,fontSize=13.sp) }
        }
    }, confirmButton={Button({
        creating=true
        vm.create(name,sample) { error=it; creating=false; if(it==null)vm.showCreate=false }
    },enabled=!creating && name.isNotBlank()) {Text(if(sample==Template.WEB)"만들고 실행" else "만들기")}},
        dismissButton={TextButton({vm.showCreate=false},enabled=!creating){Text("취소")}})
}
@Composable
fun NoProject(vm:PocketModel) {
    Column {
        Heading("프로젝트를 선택해 주세요","작업할 파일과 대화는 프로젝트별로 보관해요.")
        FullButton("새 프로젝트") { vm.showCreate=true }
        TaskRow(Icons.Rounded.Folder,"프로젝트 목록") {vm.go(Page.PROJECTS,true)}
    }
}

@Composable
fun Settings(vm:PocketModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp)) {
        Section("연결")
        TaskRow(Icons.Rounded.InstallMobile,"실행 환경",if (vm.runtimeReady) "기기에서 설치 상태 확인" else "Termux 연결 및 Ubuntu 설치") {vm.go(Page.SETUP)}
        TaskRow(Icons.Rounded.Build,"개발 도구","Python, Node.js, Git, 로컬 서버") { vm.go(Page.RUNTIME) }
        TaskRow(Icons.Rounded.AutoAwesomeMotion,"스킬","자주 하는 일을 저장하고 다시 사용해요.") { vm.go(Page.SKILLS) }
        TaskRow(Icons.Rounded.Hub,"MCP 도구","기기 도구와 외부 서버 연결") { vm.go(Page.MCP) }
        TaskRow(Icons.Rounded.TouchApp,"휴대폰 제어","계산기 조작과 다운로드 파일 정리") { vm.openPhone("") }
        Section("화면")
        Row(Modifier.padding(horizontal=20.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            listOf("시스템","라이트","다크").forEachIndexed { i,s ->
                FilterChip(vm.theme==i,{vm.options(mode=i)},label={Text(s)})
            }
        }
        Section("보안")
        TaskRow(Icons.Rounded.ManageSearch,"실행 기록","최근 150건을 이 기기에 보관해요.") {vm.go(Page.AUDIT)}
        TaskRow(Icons.Rounded.StopCircle,"전체 중단","진행 중인 작업 종료 및 모든 예약 일시정지") {vm.stop()}
        Info("Mobile Workbench 0.1.0    •    개인 테스트용\n대화와 실행 기록은 기기 키로 암호화됩니다. 프로젝트 파일은 앱 전용 저장소에 보관합니다.")
    }
}

@Composable
private fun Step(index:Int, title:String, detail:String, done:Boolean, body:@Composable ColumnScope.()->Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(28.dp).background(if(done) palette.primaryContainer else palette.surfaceContainer,CircleShape), contentAlignment=Alignment.Center){
            if(done) Icon(Icons.Rounded.Check,null,tint=palette.primary,modifier=Modifier.size(18.dp))
            else Text(index.toString(),fontSize=14.sp,color=palette.onSurfaceVariant,fontWeight=FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(title,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            Text(detail,fontSize=14.sp,color=palette.onSurfaceVariant,lineHeight=21.sp)
            body()
        }
    }
}

@Composable
fun Setup(vm:PocketModel) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val installed = remember(vm.lastSetupTime){ vm.engine.isInstalled() }
    val trusted = remember(vm.lastSetupTime){ vm.engine.isTrusted() }
    val permit = remember(vm.lastSetupTime){ trusted && vm.engine.hasPermission() }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.lastSetupTime=System.currentTimeMillis()
        if(!it) vm.notice="권한이 없으면 Termux에서 명령을 시작할 수 없어요."
    }
    val abi=Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }
    val space=remember(vm.lastSetupTime) { StatFs(ctx.filesDir.absolutePath).availableBytes / 1_073_741_824.0 }
    val checks = listOf(abi!=null, space>=4, installed && permit && vm.runtimeReady) +
        (if(BuildConfig.AGENT_LAB) listOf(vm.cliReady,vm.signedIn,vm.tested) else emptyList()) +
        listOf(vm.projects.isNotEmpty())
    val busy=vm.running!=null
    val setupCmd="mkdir -p ~/.termux && printf '\\nallow-external-apps=true\\n' >> ~/.termux/termux.properties && termux-reload-settings"
    fun open(intent:Intent?) {
        if(intent==null || runCatching {ctx.startActivity(intent)}.isFailure) vm.notice="열 수 있는 앱이 없어요. 설치 안내의 링크를 확인해 주세요."
    }
    var ask by remember { mutableStateOf<EngineKind?>(null) }
    var showCommands by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp)) {
        if (!vm.hasStarted) {
            Heading("휴대폰에서 바로 개발하기","체크리스트 예제를 열고 코드를 바꿔 보세요. HTML은 별도 설치 없이 바로 실행돼요.")
            Spacer(Modifier.height(9.dp))
            FullButton("첫 프로젝트 만들기", !busy) { vm.showCreate=true }
            Spacer(Modifier.height(13.dp))
            HorizontalDivider(Modifier.padding(horizontal=20.dp),color=palette.outlineVariant)
        }
        Section("개발 환경 준비",checks.count{it}.toString()+" / "+checks.size)
        LinearProgressIndicator(progress={checks.count{it}/checks.size.toFloat()}, modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=6.dp)
            .height(6.dp).clip(CircleShape),color=palette.primary,trackColor=palette.surfaceContainerHigh)
        if(vm.status.isNotBlank()) Info(vm.error ?: vm.status, vm.error!=null)
        Step(1,"기기 확인", "Android "+Build.VERSION.RELEASE+"    "+(abi ?: "지원하는 64비트 환경을 찾지 못했어요."),checks[0])
        Step(2,"저장 공간",String.format(Locale.KOREA,"%.1fGB 남음   /   4GB 이상 권장",space),checks[1])
        Step(3,"개발 환경 설치", if(vm.runtimeReady && permit) "Ubuntu, Python, Node.js, Git 확인 완료" else "Termux를 한 번 열어 준비해 주세요. 설치에는 Wi-Fi를 권장해요.",checks[2]) {
            if (!installed || !trusted) {
                if(installed) Text("현재 설치된 Termux의 서명을 확인할 수 없어요. 기존 데이터가 있다면 백업 후 설치 방식을 확인하세요.",fontSize=13.sp,color=palette.error)
                OutlinedButton({open(Intent(Intent.ACTION_VIEW,Uri.parse("https://f-droid.org/packages/com.termux/")))}) { Text("F-Droid에서 Termux 받기") }
            } else {
                if(!permit || !vm.runtimeReady || showCommands) {
                    Text("최초 한 번만 아래 버튼으로 설정을 복사한 뒤 Termux에 길게 눌러 붙여넣고 Enter를 누르세요.",
                        fontSize=13.sp,color=palette.onSurfaceVariant,modifier=Modifier.padding(top=9.dp))
                    Text("명령 실행 권한을 받은 앱이 Termux를 쓸 수 있게 됩니다. 믿을 수 있는 앱에만 권한을 주세요.",fontSize=12.sp,color=palette.secondary)
                    OutlinedButton({clip.setText(AnnotatedString(setupCmd));open(ctx.packageManager.getLaunchIntentForPackage("com.termux"))}) {Text("설정 복사하고 Termux 열기")}
                    if(!permit) Button({grant.launch(TermuxEngine.PERMISSION)}) {Text("명령 실행 권한 허용")}
                    TextButton({open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))}){Text("앱 권한 설정 열기")}
                } else TextButton({showCommands=true}){Text("연결 설정 다시 보기")}
                if(permit) Button({ask=EngineKind.INSTALL_RUNTIME},enabled=abi!=null && !busy) {
                    Text(if(vm.runtimeReady)"개발 환경 다시 확인" else "개발 환경 설치")
                }
            }
        }
        if (BuildConfig.AGENT_LAB) {
        Step(4,"외부 CLI 설치","Anthropic의 공식 Claude Code 설치 프로그램을 이 기기에서 실행해요. 직접 가입하거나 로그인하기 전에 이용 조건을 확인하세요.",vm.cliReady) {
            OutlinedButton({ask=EngineKind.INSTALL_CLI},enabled=vm.runtimeReady && permit && !busy){ Text(if(vm.cliReady)"설치 다시 확인" else "공식 CLI 설치") }
        }
        Step(5,"내 구독으로 로그인","Termux에서 공식 CLI가 로그인을 진행해요. 브라우저 인증을 끝낸 뒤 여기로 돌아오세요.",vm.signedIn) {
            if(!vm.signedIn) Button({vm.login()},enabled=permit && vm.cliReady && !busy) {Text("공식 로그인 열기")}
            Row {
                OutlinedButton({vm.execute(EngineRequest(EngineKind.STATUS))},enabled=permit && !busy){Text("로그인 확인")}
                if(vm.signedIn) TextButton({ask=EngineKind.LOGOUT},enabled=!busy) { Text("로그아웃") }
            }
        }
        Step(6,"작동 확인","짧은 질문을 한 번 보내요. 구독 사용량이 차감될 수 있어요.",vm.tested) {
            OutlinedButton({vm.execute(EngineRequest(EngineKind.TEST,model=vm.model))},enabled=vm.signedIn && !busy) {Text("응답 테스트")}
        }
        }
        Step(checks.size,"프로젝트 시작",vm.selected?.name ?: "작업할 파일을 이 기기에 저장해요.",vm.projects.isNotEmpty())
        if(vm.error!=null) Info(vm.error.orEmpty(),true)
        if(vm.selected==null) FullButton("프로젝트 만들기",!busy){vm.showCreate=true}
        else FullButton("프로젝트 열기",!busy){vm.start();vm.selected?.let(vm::openProject)}
    }
    ask?.let { k -> AlertDialog(onDismissRequest={ask=null},title={Text(k.caption())},
        text={Text(when(k){
            EngineKind.INSTALL_RUNTIME -> "Termux 패키지 저장소와 Ubuntu 이미지 저장소에서 개발 도구를 내려받습니다. 설치하는 동안 앱을 열어 두세요."
            EngineKind.INSTALL_CLI -> "claude.ai에서 공식 설치 프로그램을 내려받아 실행합니다. 이 단계에서 계정에 로그인하지 않습니다."
            else -> "이 기기의 Mobile Workbench용 Ubuntu에서 공식 CLI 로그인을 해제할까요?"
        })},confirmButton={Button({ask=null;vm.execute(EngineRequest(k))}){Text("계속")}},dismissButton={TextButton({ask=null}){Text("취소")}}) }
}

@Composable
fun RuntimeTools(vm:PocketModel) {
    val dir=vm.selected
    if(dir==null){NoProject(vm);return}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp)) {
        Heading(dir.name,"코드 실행 전 명령과 범위를 확인해 주세요. 프로젝트 복사본에서 실행합니다.")
        if (!vm.runtimeReady || !vm.engine.hasPermission()) {
            TaskRow(Icons.Rounded.InstallMobile,"개발 환경 준비","Termux 연결과 설치 상태 확인") { vm.go(Page.SETUP) }
        }
        if(vm.status.isNotEmpty()) {
            Section("실행 결과")
            Info(vm.error ?: vm.status,vm.error!=null)
            if(vm.output.isNotEmpty()) SelectionContainer {
                Text(vm.output,modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=6.dp)
                    .background(palette.surfaceContainerLow,RoundedCornerShape(14.dp)).padding(13.dp),
                    fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=19.sp)
            }
        }
        Section("웹앱")
        if(usesVite(dir)) Info("React와 Vite 프로젝트예요. 처음 한 번 패키지를 설치하고 Vite 서버를 실행하세요. 변경 후에는 서버를 다시 시작해 주세요.")
        else TaskRow(Icons.Rounded.PlayCircle,"HTML 미리보기","index.html을 로컬에서 실행") {vm.openPreview()}
        listOf(EngineKind.PYTHON_SERVER to "127.0.0.1에서 정적 파일 제공", EngineKind.NPM_INSTALL to "npm에서 의존성 설치 (스크립트 제외)",
            EngineKind.VITE to "Vite 기반 프로젝트 실행",EngineKind.GIT_STATUS to "수정한 파일 목록", EngineKind.GIT_DIFF to "앱 기준점과 변경 내용 비교").forEach { (kind,desc) ->
            TaskRow(Icons.Rounded.Code,kind.caption(),desc) {
                if(!vm.runtimeReady || !vm.engine.hasPermission()) vm.go(Page.SETUP)
                else if(vm.running==null)vm.execute(EngineRequest(kind,dir))
                else vm.notice="실행 중인 작업을 먼저 중단해 주세요."
            }
        }
        Section("스크립트")
        TaskRow(Icons.Rounded.FolderOpen,"실행할 파일 열기","파일 목록에서 .py 또는 .js 파일을 선택해 주세요.") {vm.openProject(dir)}
    }
}

@Composable
fun History(vm:PocketModel) {
    var query by remember { mutableStateOf("") }
    val rows=remember(query,vm.chats) { vm.chats.filter { t ->
        t.title.contains(query,true) || t.project.contains(query,true) || t.messages.any{it.body.contains(query,true)}
    } }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=22.dp)) {
        item {
            OutlinedTextField(query,{query=it},placeholder={Text("제목, 내용, 프로젝트 검색")},leadingIcon={Icon(Icons.Rounded.Search,null)},
                singleLine=true,modifier=Modifier.padding(horizontal=20.dp,vertical=10.dp).fillMaxWidth(),shape=RoundedCornerShape(15.dp))
            if(rows.isEmpty()) Info(if(query.isBlank()) "아직 저장한 대화가 없어요." else "일치하는 대화가 없어요.")
        }
        items(rows,key={it.id}) {Recent(vm,it)}
    }
}
@Composable
fun Audit(vm:PocketModel) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=26.dp)) {
        item {Info("최근 150건만 기기에 보관해요. 파일 내용과 인증 정보는 기록하지 않아요.")}
        items(vm.records) { r ->
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=11.dp)) {
                Text(stamp(r.time),fontSize=12.sp,color=palette.onSurfaceVariant)
                Text(r.title,fontWeight=FontWeight.Bold,fontSize=16.sp)
                Text(r.detail,fontSize=14.sp)
            }
        }
    }
}
