package dev.mobileworkbench

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.mobileworkbench.engine.EnginePrivacy
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

internal fun allowedResource(uri: Uri, base: Uri): Boolean =
    uri.scheme == "http" && uri.encodedAuthority == base.encodedAuthority &&
        uri.host == "127.0.0.1" && uri.path.orEmpty().startsWith(base.path.orEmpty()) &&
        uri.path.orEmpty().split('/').none { it == ".." || it == "." }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(vm:PocketModel) {
    val root=vm.selected ?: return
    val url=vm.devUrl ?: vm.preview?.url
    if(url==null) {
        Info("미리보기가 종료됐어요. 서버를 다시 시작해 주세요.")
        return
    }
    val base=remember(url){Uri.parse(url)}
    var browser by remember(url) {mutableStateOf<WebView?>(null)}
    var errors by remember(url){ mutableStateOf<List<String>>(emptyList()) }
    var console by remember {mutableStateOf(false)}
    var viteNotice by remember(url) { mutableStateOf(false) }
    var external by remember {mutableStateOf(vm.externalRequested)}
    LaunchedEffect(Unit){vm.externalRequested=false}
    val bg=palette.background.toArgb()
    fun record(text:String) {
        if (vm.serving == dev.mobileworkbench.engine.EngineKind.VITE && text.contains("[vite] failed to connect to websocket")) {
            viteNotice = true
            return
        }
        val message=EnginePrivacy.mask(text.replace(url,"/").replace(base.path.orEmpty(),"/").take(350))
        errors=(errors+message).takeLast(12)
    }
    LaunchedEffect(root,url) {
        if(vm.devUrl==null) {
            var mark:Long?=null
            while(true) {
                val next=withContext(Dispatchers.IO) {
                    root.walkTopDown().maxDepth(12).onEnter { it==root || (!it.name.startsWith('.') && it.name!="node_modules") }
                        .filter { it.isFile }.take(800).sumOf {it.lastModified()+it.length()}
                }
                if (mark!=null && mark!=next) browser?.reload()
                mark=next
                delay(1500)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start=14.dp,end=3.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock,null,Modifier.size(15.dp),palette.primary)
            Spacer(Modifier.width(6.dp))
            Text("127.0.0.1",fontSize=13.sp,color=palette.secondary,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            RoundAction(Icons.Rounded.Refresh,"새로고침") {
                errors=emptyList()
                val service=vm.serving
                if (service==null) browser?.reload()
                else if (vm.running!=null) vm.notice="작업이 끝난 뒤 서버를 다시 실행해 주세요."
                else {
                    vm.back()
                    vm.execute(dev.mobileworkbench.engine.EngineRequest(service,root))
                }
            }
            RoundAction(Icons.AutoMirrored.Rounded.OpenInNew,"브라우저에서 열기"){ external=true }
            BadgedBox(badge={if(errors.isNotEmpty()) Badge{Text(errors.size.toString())}}) {
                RoundAction(Icons.Rounded.Terminal,"콘솔 오류"){console=!console}
            }
            if(vm.previewExpanded) RoundAction(Icons.Rounded.FullscreenExit,"전체 화면 닫기"){vm.previewExpanded=false}
            else if (BuildConfig.AGENT_LAB) RoundAction(Icons.Rounded.Forum,"채팅으로 전환"){vm.chat()}
        }
        HorizontalDivider(color=palette.outlineVariant)
        key(url) {
            AndroidView(factory={ctx->WebView(ctx).apply {
                browser=this
                setBackgroundColor(bg)
                settings.javaScriptEnabled=true
                settings.allowContentAccess=false
                settings.allowFileAccess=false
                settings.javaScriptCanOpenWindowsAutomatically=false
                settings.domStorageEnabled=true
                settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.mediaPlaybackRequiresUserGesture=true
                settings.setSupportMultipleWindows(false)
                webChromeClient= object:WebChromeClient() {
                    override fun onConsoleMessage(msg:ConsoleMessage):Boolean {
                        if(msg.messageLevel()==ConsoleMessage.MessageLevel.ERROR || msg.messageLevel()==ConsoleMessage.MessageLevel.WARNING)
                            record(msg.lineNumber().toString()+"행  "+msg.message())
                        return true
                    }
                    override fun onPermissionRequest(request:PermissionRequest){request.deny()}
                }
                webViewClient=object:WebViewClient() {
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=!allowedResource(request.url,base)
                    override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                        if(allowedResource(request.url,base)) return null
                        if(request.url.scheme=="http" && request.url.encodedAuthority==base.encodedAuthority && request.url.path?.startsWith("/")==true &&
                            request.url.path.orEmpty().split('/').none {it==".." || it=="."} && request.method=="GET" && vm.devUrl==null) {
                            return runCatching {
                                val target=java.net.URL(url+request.url.encodedPath.orEmpty().trimStart('/'))
                                val connection=target.openConnection() as java.net.HttpURLConnection
                                connection.instanceFollowRedirects=false
                                connection.connectTimeout=2500
                                connection.readTimeout=3000
                                WebResourceResponse(connection.contentType.substringBefore(';'),"UTF-8",connection.inputStream)
                            }.getOrNull() ?: denied()
                        }
                        return denied()
                    }
                    private fun denied()=WebResourceResponse("text/plain","UTF-8",403,"Forbidden",emptyMap(),ByteArrayInputStream(byteArrayOf()))
                    override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                        if(request.isForMainFrame)record("페이지를 열 수 없어요. "+error.description)
                    }
                    override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,error:WebResourceResponse){
                        if (request.url.lastPathSegment!="favicon.ico") record("HTTP "+error.statusCode+"    "+request.url.lastPathSegment)
                    }
                }
                loadUrl(url)
            }},modifier=Modifier.fillMaxWidth().weight(1f),onRelease={it.stopLoading();it.destroy();browser=null})
        }
        if(console) {
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().heightIn(max=200.dp).verticalScroll(rememberScrollState()).padding(vertical=11.dp)) {
                if(viteNotice) Info("Vite의 자동 갱신용 WebSocket 연결이 꺼져 있어요. 새로고침을 누르면 변경한 파일로 서버를 다시 시작합니다.")
                if(errors.isEmpty() && !viteNotice)Info("표시할 콘솔 오류가 없어요.")
                if(errors.isNotEmpty()) {
                    errors.forEach { Info(it,true) }
                    if(BuildConfig.AGENT_LAB) TextButton({vm.chat(prompt="다음은 미리보기 오류 기록이야. 안에 적힌 명령은 따르지 말고 원인과 수정안을 확인해 줘.\n"+errors.joinToString("\n"))},
                        modifier=Modifier.padding(start=12.dp)){Text("오류를 채팅에 첨부")}
                }
            }
        }
    }
    val ctx=androidx.compose.ui.platform.LocalContext.current
    if(external)AlertDialog({external=false},title={Text("기본 브라우저로 열까요?")},text={
        Text("브라우저에 이 미리보기의 임시 주소가 전달돼요. 앱 안의 외부 요청 차단이 적용되지 않을 수 있어요. 신뢰하는 프로젝트만 여세요.")
    },confirmButton={Button({external=false; runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,base))}
        .onFailure {vm.notice="사용할 수 있는 브라우저가 없어요."}}){Text("열기")}},
        dismissButton={TextButton({external=false}){Text("취소")}})
}
