package dev.mobileworkbench

import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.TextView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import dev.mobileworkbench.engine.EngineKind
import java.io.File

@Composable
private fun Markdown(body:String) {
    val ctx=LocalContext.current
    val render=remember(ctx){ Markwon.create(ctx) }
    val clip=LocalClipboardManager.current
    val fg=palette.onSurface.toArgb()
    val blocks=remember(body) { body.split("```") }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        blocks.forEachIndexed { i, part ->
            if(i%2==0) {
                if(part.isNotBlank()) AndroidView(factory={ c->
                    TextView(c).apply { textSize=16f; setLineSpacing(0f,1.24f);setTextIsSelectable(true) }
                },update={ view->
                    view.setTextColor(fg)
                    if(view.tag!=part) {
                        val text=android.text.SpannableString(render.toMarkdown(part.trim()))
                        text.getSpans(0,text.length,android.text.style.ClickableSpan::class.java).forEach(text::removeSpan)
                        view.text=text
                        view.tag=part
                    }
                },modifier=Modifier.fillMaxWidth())
            } else {
                val code=part.substringAfter('\n',part).trimEnd()
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(palette.surfaceContainerLow)) {
                    Row(Modifier.fillMaxWidth().padding(start=13.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(part.substringBefore('\n',"코드").take(24).ifBlank { "코드" },fontSize=12.sp,color=palette.secondary,modifier=Modifier.weight(1f))
                        TextButton({clip.setText(AnnotatedString(code))}) {Text("복사")}
                    }
                    SelectionContainer { Text(code,fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=20.sp,
                        modifier=Modifier.horizontalScroll(rememberScrollState()).padding(start=13.dp,end=13.dp,bottom=16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun Bubble(vm:PocketModel,line:Line) {
    when(line.role) {
        "user" -> Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
            SelectionContainer {
                Text(line.body,fontSize=16.sp,lineHeight=23.sp,modifier=Modifier.widthIn(max=292.dp)
                    .background(palette.surfaceContainer,RoundedCornerShape(19.dp,19.dp,5.dp,19.dp))
                    .padding(horizontal=16.dp,vertical=12.dp))
            }
        }
        "assistant" -> Markdown(line.body)
        "changes" -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.primaryContainer)
            .clickable { vm.selected?.let(vm::openProject) }.padding(14.dp)) {
            Text("변경한 파일 보기",fontWeight=FontWeight.Bold,color=palette.onPrimaryContainer)
            Text(line.body,fontSize=13.sp,maxLines=5,overflow=TextOverflow.Ellipsis,color=palette.onPrimaryContainer)
        }
        else -> Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(if (line.role=="error") Icons.Rounded.ErrorOutline else Icons.Rounded.Construction,null,
                Modifier.size(17.dp),palette.onSurfaceVariant)
            Text(line.body,fontSize=14.sp, lineHeight=21.sp, color=if(line.role=="error") palette.error else palette.onSurfaceVariant)
        }
    }
}
@Composable
fun Chat(vm:PocketModel,dir:File) {
    val session=vm.current
    val lines=session?.messages.orEmpty()
    val state=rememberLazyListState()
    val focus=LocalFocusManager.current
    var options by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var attachments by remember { mutableStateOf(false) }
    val filePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if(it!=null)vm.attach(it) }
    val speech=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        it.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { spoken ->
            vm.draft = (vm.draft+" "+spoken).trim()
        }
    }
    LaunchedEffect(session?.id, lines.size, vm.partial.length/80) {
        if(lines.isNotEmpty() && (!state.isScrollInProgress || vm.partial.isEmpty())) {
            val end=lines.size + if(vm.partial.isNotEmpty()) 1 else 0
            if (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let{ it>=end-3 }!=false || vm.partial.isEmpty()) state.scrollToItem(end-1)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!vm.online) Info("인터넷 연결이 끊겼어요. 메시지는 전송하지 않아요.",true)
        Row(Modifier.padding(start=17.dp,end=5.dp).fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { vm.openProject(dir) }
                .padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Rounded.FolderOpen,null,Modifier.size(19.dp),palette.primary)
                Spacer(Modifier.width(7.dp))
                Text(dir.name,fontSize=14.sp,color=palette.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if(File(dir,"index.html").isFile || vm.devUrl!=null)
                TextButton({ vm.openPreview() }) { Icon(Icons.Rounded.PlayArrow,null,Modifier.size(18.dp)); Text("미리보기",fontSize=13.sp) }
            Box {
                RoundAction(Icons.Rounded.MoreHoriz,"대화 메뉴") {options=true}
                DropdownMenu(options,{options=false}) {
                    DropdownMenuItem({ Text("대화 이름 변경") },{options=false;rename=true},enabled=session!=null)
                    DropdownMenuItem({ Text("스킬 열기") },{options=false;vm.go(Page.SKILLS)})
                    DropdownMenuItem({ Text("개발 도구") },{options=false;vm.go(Page.RUNTIME)})
                    DropdownMenuItem({ Text("공식 CLI 연결") },{options=false;vm.go(Page.SETUP)})
                }
            }
        }
        if(lines.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=17.dp)) {
                Spacer(Modifier.height(12.dp))
                Mark(42)
                Spacer(Modifier.height(16.dp))
                Text("무엇을 만들까요?",fontSize=25.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.5).sp)
                Text(if(vm.signedIn)"이 프로젝트 안에서 작업할게요." else "Claude Code를 연결하면 요청을 보낼 수 있어요.",
                    fontSize=14.sp,lineHeight=21.sp,color=palette.onSurfaceVariant,modifier=Modifier.padding(vertical=7.dp))
                if(!vm.signedIn) TextButton({vm.go(Page.SETUP)}){Text("계정 연결하기")}
                Spacer(Modifier.height(6.dp))
                listOf("할 일을 관리하는 웹앱을 만들어줘","이 프로젝트 구조를 설명해줘","계산기에서 123 곱하기 456을 계산해줘").forEach { text ->
                    Row(Modifier.fillMaxWidth().clickable { vm.draft=text }.padding(vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Text(text,fontSize=14.sp,modifier=Modifier.weight(1f))
                        Icon(Icons.Rounded.NorthWest,null,Modifier.size(17.dp),palette.outline)
                    }
                    HorizontalDivider(color=palette.outlineVariant)
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state,contentPadding=PaddingValues(horizontal=18.dp,vertical=16.dp),
                verticalArrangement=Arrangement.spacedBy(17.dp)) {
                items(lines) { Bubble(vm,it) }
                if(vm.partial.isNotEmpty()) item { Text(vm.partial,lineHeight=24.sp) }
                if(vm.running==null && lines.any{it.role=="user"}) item {
                    TextButton({vm.draft=lines.last{it.role=="user"}.body.substringBefore("\n첨부  ")}) {
                        Icon(Icons.Rounded.Refresh,null,Modifier.size(17.dp));Text("다시 요청",fontSize=13.sp)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal=13.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.surfaceContainerLow)
            .border(1.dp,palette.outlineVariant,RoundedCornerShape(24.dp))) {
            vm.attachment?.let { a ->
                Row(Modifier.padding(start=17.dp,end=7.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(a.name,Modifier.weight(1f),color=palette.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                    RoundAction(Icons.Rounded.Close,"첨부 해제"){vm.attachment=null}
                }
            }
            BasicTextField(vm.draft,{vm.draft=it.take(16000)},Modifier.fillMaxWidth().padding(start=17.dp,end=17.dp,top=14.dp,bottom=7.dp)
                .heightIn(min=30.dp,max=132.dp),textStyle=TextStyle(color=palette.onSurface,fontSize=16.sp,lineHeight=23.sp),
                cursorBrush=SolidColor(palette.primary),decorationBox={inner->
                    if(vm.draft.isEmpty())Text("작업을 요청하세요",color=palette.onSurfaceVariant,fontSize=16.sp)
                    inner()
                })
            Row(Modifier.padding(start=2.dp,end=8.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
                Box {
                    RoundAction(Icons.Rounded.Add,"첨부") {attachments=true}
                    DropdownMenu(attachments,{attachments=false}) {
                        DropdownMenuItem({Text("이미지 첨부")},{attachments=false;filePicker.launch(arrayOf("image/png","image/jpeg","image/webp","image/gif"))})
                        DropdownMenuItem({Text("텍스트 파일 첨부")},{attachments=false;filePicker.launch(arrayOf("text/*","application/json","application/javascript","application/xml"))})
                        DropdownMenuItem({Text("스킬 사용")},{attachments=false;vm.go(Page.SKILLS)})
                    }
                }
                Box {
                    TextButton({modelMenu=true},contentPadding=PaddingValues(horizontal=5.dp)){
                        Text(vm.model.replaceFirstChar { it.uppercase() },color=palette.onSurface,fontSize=14.sp)
                        Icon(Icons.Rounded.ExpandMore,null,tint=palette.onSurfaceVariant,modifier=Modifier.size(17.dp))
                    }
                    DropdownMenu(modelMenu,{modelMenu=false}) {
                        listOf("sonnet","opus","haiku").forEach { value ->
                            DropdownMenuItem({Text(value.replaceFirstChar{it.uppercase()})},{vm.options(agent=value);modelMenu=false})
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                RoundAction(Icons.Rounded.MicNone,"한국어 음성 입력"){
                    runCatching { speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ko-KR").putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)) }
                        .onFailure {vm.notice="이 기기에 음성 인식 앱이 없어요."}
                }
                val busy=vm.running!=null
                val enabled=busy || vm.draft.isNotBlank()
                IconButton({focus.clearFocus(); if(busy)vm.stopTask() else vm.send()},enabled=enabled,
                    modifier=Modifier.size(40.dp).background(if(busy)palette.error else if(enabled)palette.primary else palette.surfaceContainerHighest,CircleShape)) {
                    Icon(if(busy)Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,if(busy)"작업 중단" else "보내기",
                        tint=if(!enabled)palette.outline else if(busy)palette.onError else palette.onPrimary)
                }
            }
        }
        Text(if((vm.draft.contains("계산기") && vm.draft.any(Char::isDigit)) ||
            (vm.draft.contains("다운로드") && vm.draft.contains("정리")) ||
            (vm.draft.contains("브라우저") && (vm.draft.contains("웹앱") || vm.draft.contains("미리보기"))))
                "기기에서 직접 확인 후 실행해요." else
            "요청과 첨부는 공식 CLI를 통해 Anthropic으로 전송돼요.",fontSize=11.sp,
            color=palette.onSurfaceVariant,modifier=Modifier.align(Alignment.CenterHorizontally).padding(vertical=7.dp))
    }
    if(rename && session!=null) {
        var title by remember {mutableStateOf(session.title)}
        AlertDialog({rename=false},title={Text("대화 이름")},text={OutlinedTextField(title,{title=it.take(65)},singleLine=true)},
            confirmButton={TextButton({vm.rename(title);rename=false},enabled=title.isNotBlank()){Text("저장")}},
            dismissButton={TextButton({rename=false}){Text("취소")}})
    }
}
