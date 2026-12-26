package dev.mobileworkbench.extra

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import dev.mobileworkbench.workspace.*
import java.io.File
import java.util.Locale

internal fun category(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
    "jpg", "png", "jpeg", "heic", "gif", "bmp", "webp", "avif", "svg" -> "이미지"
    "pdf", "txt", "md", "doc", "docx", "hwp", "hwpx", "ppt", "pptx", "rtf" -> "문서"
    "xls", "xlsx", "csv", "tsv", "ods" -> "표"
    "m4a", "mp3", "wav", "ogg", "opus", "aac", "flac" -> "오디오"
    "mp4", "mkv", "webm", "mov", "avi" -> "동영상"
    "zip", "rar", "7z", "tar", "gz" -> "압축"
    "kt", "kts", "js", "jsx", "ts", "tsx", "css", "html", "py", "java", "json", "xml" -> "코드"
    else -> "기타"
}

private data class Picked(val uri: Uri, val path: String)

private fun selectedFiles(ctx: Context, uris: List<Uri>): List<Picked> {
    require(uris.size in 1..100)
    var bytes = 0L
    val seen = mutableSetOf<String>()
    val picked = uris.distinct().map { uri ->
        require(uri.scheme == "content" && uri.authority != null)
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val name = ctx.contentResolver.query(uri, columns, null, null, null).use { reader ->
            require(reader != null && reader.moveToFirst())
            val size = reader.getColumnIndex(OpenableColumns.SIZE)
            if (size >= 0 && !reader.isNull(size)) {
                val n = reader.getLong(size)
                require(n in 0L..Limits.FILE_SIZE.toLong())
                bytes += n
                require(bytes <= Limits.TOTAL)
            }
            safeSegment(reader.getString(reader.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
        }
        require(!excluded(name) && !name.startsWith('.') && seen.add(name.lowercase(Locale.ROOT)))
        Picked(uri, category(name) + "/" + name)
    }
    return picked.sortedBy { it.path }
}

private suspend fun copyFiles(ctx: Context, name: String, entries: List<Picked>): File = withContext(Dispatchers.IO) {
    val intake = Intake()
    entries.forEach {
        currentCoroutineContext().ensureActive()
        requireNotNull(ctx.contentResolver.openInputStream(it.uri)).use { input -> intake.read(it.path, input) }
    }
    val files = intake.finish(name, false).projectFiles()
    currentCoroutineContext().ensureActive()
    Workspaces(ctx).importProject(name, files)
}

@Composable
internal fun OrganizeFiles(onImported: (File) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<List<Picked>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var running by remember { mutableStateOf<Job?>(null) }
    val contract = remember { object : ActivityResultContracts.OpenMultipleDocuments() {
        override fun createIntent(context: Context, input: Array<String>) =
            super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    } }
    val picker = rememberLauncherForActivityResult(contract) { uris ->
        if (uris.isNotEmpty()) {
            running = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    selected = withContext(Dispatchers.IO) { selectedFiles(ctx, uris) }
                    status = ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    status = "용량, 중복 이름, 숨김 파일과 인증 파일 여부를 확인해 주세요."
                } finally { running = null }
            }
            running?.let(Extras::start)
        }
    }
    SectionTitle("다운로드 파일 정리")
    Explanation("선택한 파일을 종류별로 나눠 새 프로젝트에 복사해요. 원본은 그대로 남아요. 접근성 권한은 필요 없어요.")
    Explanation("파일당 최대 2MB, 합계 24MB 이내로 100개까지 선택하세요.")
    if (running != null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton({ running?.cancel() }) { Text("중단") }
    } else {
        OutlinedButton({
            runCatching { picker.launch(arrayOf("*/*")) }.onFailure { status = "시스템 파일 선택기를 열 수 없어요." }
        }) { Text("기기에서 파일 선택") }
    }
    if (status.isNotEmpty()) Explanation(status)
    if (selected.isNotEmpty()) {
        var name by remember { mutableStateOf("다운로드 정리") }
        Editor("분류 결과 확인", { selected = emptyList() }) {
            OutlinedTextField(name, { name = it.take(56) }, Modifier.fillMaxWidth(), label = { Text("새 프로젝트 이름") }, singleLine = true)
            Explanation("확장자를 기준으로 분류해요. CLAUDE.md 같은 지시문은 검토용 텍스트 파일로 바뀌어요.")
            selected.groupBy { it.path.substringBefore('/') }.forEach { (group, entries) ->
                Text(group + " · " + entries.size + "개")
                Explanation(entries.joinToString("\n") { it.path.substringAfter('/') })
            }
            ActionButton("선택한 파일 복사", name.isNotBlank()) {
                val entries = selected
                val title = name.trim()
                selected = emptyList()
                running = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val dir = copyFiles(ctx, title, entries)
                        status = "프로젝트에서 " + dir.name + " 폴더를 확인하세요."
                        onImported(dir)
                    } catch (c: CancellationException) { throw c }
                    catch (_: Exception) { status = "복사할 수 없었어요. 프로젝트 이름과 파일 용량을 확인하세요." }
                    finally { running = null }
                }
                running?.let(Extras::start)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}
