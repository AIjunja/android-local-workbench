package dev.mobileworkbench.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal class Tasks(val repo: Workspaces, private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    fun <T> run(block: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val answer = withContext(Dispatchers.IO) { block() }
                busy = false
                success(answer)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fault: Exception) {
                error = when (fault) {
                    is SecurityException -> "선택한 위치에 접근할 수 없어요. 권한을 확인해 주세요."
                    is java.util.zip.ZipException -> "ZIP 형식을 확인해 주세요. 암호화되거나 안전하지 않은 파일은 읽을 수 없어요."
                    is java.net.UnknownHostException, is java.net.SocketTimeoutException,
                    is java.net.ConnectException -> "연결을 확인한 뒤 다시 시도해 주세요."
                    is IOException -> "파일을 처리하지 못했어요. 연결 상태, 압축 형식과 저장 공간을 확인해 주세요."
                    is IllegalArgumentException, is IllegalStateException -> fault.message?.take(170) ?: "입력을 확인해 주세요."
                    else -> "처리하지 못했어요. 파일과 저장 공간을 확인한 뒤 다시 시도해 주세요."
                }
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberTasks(): Tasks {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(app, scope) { Tasks(Workspaces(app), scope) }
}

@Composable
internal fun Tasks.Feedback() {
    var showing by remember(busy) { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) {
            kotlinx.coroutines.delay(230)
            showing = true
        }
    }
    if (busy && showing) {
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text("확인하고 있어요")
            }
        })
    }
    error?.let { detail ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("다시 확인해 주세요") },
            text = { Text(detail) }, confirmButton = { TextButton(onClick = { error = null }) { Text("확인") } })
    }
}

@Composable
internal fun ChoiceRow(
    icon: ImageVector, title: String, subtitle: String = "", onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 19.sp,
                color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing() else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SplitTabs(labels: List<String>, index: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
        .background(colors.surfaceContainerLow).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { i, title ->
            val picked = i == index
            Surface(
                onClick = { select(i) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp),
                color = if (picked) colors.surface else colors.surfaceContainerLow,
                shadowElevation = if (picked) 1.dp else 0.dp
            ) {
                Box(Modifier.heightIn(min = 42.dp).padding(5.dp), contentAlignment = Alignment.Center) {
                    Text(title, fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                        color = if (picked) colors.onSurface else colors.onSurfaceVariant, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
internal fun PromptDialog(
    title: String,
    confirm: String,
    close: () -> Unit,
    submit: () -> Unit,
    active: Boolean = true,
    dangerous: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(onDismissRequest = close, title = { Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        },
        confirmButton = {
            Button(onClick = submit, enabled = active, colors = ButtonDefaults.buttonColors(
                containerColor = if (dangerous) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = close) { Text("취소") } })
}

@Composable
internal fun ChoiceDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = close, title = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = close) { Icon(Icons.Rounded.Close, "닫기") }
        }
    }, text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content) }, confirmButton = {})
}

@Composable
internal fun GitHubDialog(tasks: Tasks, close: () -> Unit, receive: (Imported) -> Unit, prefill: String = "") {
    var url by remember { mutableStateOf(prefill) }
    PromptDialog("GitHub에서 가져오기", "가져오기", close, {
        val address = url
        tasks.run({ GitHubSource.parse(address).download() }) {
            close()
            receive(it)
        }
    }, url.isNotBlank()) {
        Text("공개 저장소 또는 폴더 주소를 입력하세요. GitHub에 다운로드 요청을 보내고 현재 파일만 가져와요.")
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("저장소 주소") },
            placeholder = { Text("https://github.com/소유자/저장소") }, modifier = Modifier.fillMaxWidth())
        Hint("Git 기록과 비공개 저장소는 지원하지 않아요. 프로젝트가 외부에 전송되지는 않아요.")
    }
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp, lineHeight = 20.sp)
}

@Composable
internal fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
}
