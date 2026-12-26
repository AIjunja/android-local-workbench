package dev.mobileworkbench.workspace

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

internal data class Imported(
    val title: String,
    val items: Map<String, ByteArray>,
    val source: String? = null
) {
    fun projectFiles(): Map<String, ByteArray> = buildMap {
        for ((path, bytes) in items) {
            if (excluded(path)) continue
            val name = path.substringAfterLast('/')
            // Imported instructions are inert until reviewed and copied into CLAUDE.md by the user.
            val destination = if (name.equals("CLAUDE.md", true) || name.equals("CLAUDE.local.md", true))
                "$path.review.txt" else path
            validPath(destination)
            require(put(destination, bytes) == null) { "이름이 겹치는 파일이 있어요. 압축 내용을 확인해 주세요." }
        }
    }

    fun skillPaths() = items.keys.filter {
        it.substringAfterLast('/') == "SKILL.md" && it.split('/').none { p -> p == ".git" || p == "node_modules" }
    }.sorted()

    fun skill(path: String): SkillDraft {
        require(path in skillPaths()) { "SKILL.md 파일을 찾지 못했어요." }
        val data = items.getValue(path)
        require(data.size <= Limits.SKILL_SIZE) { "스킬은 64KB까지 가져올 수 있어요." }
        val parent = path.substringBeforeLast('/', "")
        val prefix = parent.takeIf { it.isNotEmpty() }?.let { "$it/" }.orEmpty()
        return parseSkill(
            utf8(data), parent.substringAfterLast('/').ifBlank { title },
            items.keys.filter { it != path && it.startsWith(prefix) }.map { it.removePrefix(prefix) }
        )
    }
}

internal class Intake {
    private val items = linkedMapOf<String, ByteArray>()
    private var total = 0
    private var count = 0

    fun read(path: String, input: InputStream, directory: Boolean = false) {
        // A ZIP may wrap a full-length project path in one named directory.
        safeSegment(path.substringBefore('/'))
        validPath(path.substringAfter('/'))
        require(++count <= 2400) { "압축 항목은 폴더를 포함해 2,400개까지 지원해요." }
        if (directory) {
            require(input.read() == -1) { "올바르지 않은 폴더 항목이에요." }
            return
        }
        require(items.size < Limits.COUNT) { "파일 수를 800개 이하로 줄여 주세요." }
        val data = input.bounded(minOf(Limits.TOTAL - total, Limits.FILE_SIZE))
        total += data.size
        require(items.put(path, data) == null) { "압축 파일에 같은 경로가 두 번 들어 있어요." }
    }

    fun finish(name: String, unwrap: Boolean, github: GitHubSource? = null): Imported {
        require(items.isNotEmpty()) { "가져올 파일이 없어요." }
        val first = items.keys.first().substringBefore('/')
        val wrapper = if (unwrap && items.keys.all { it.startsWith("$first/") }) "$first/" else ""
        val selected = github?.path?.takeIf { it.isNotBlank() }?.let { "$it/" }.orEmpty()
        val prefix = wrapper + selected
        val result = items.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
        require(result.isNotEmpty()) { "선택한 폴더를 저장소에서 찾을 수 없어요." }
        result.keys.forEach(::validPath)
        return Imported(
            github?.name ?: if (wrapper.isEmpty()) name else first,
            result, github?.source
        )
    }
}

internal fun unzip(input: InputStream, name: String = "가져온 프로젝트", github: GitHubSource? = null): Imported {
    val intake = Intake()
    ZipInputStream(input.buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val path = if (entry.isDirectory) entry.name.removeSuffix("/") else entry.name
            intake.read(path, zip, entry.isDirectory)
            zip.closeEntry()
        }
    }
    return intake.finish(name, true, github)
}

internal fun folder(context: Context, uri: Uri): Imported {
    val root = requireNotNull(DocumentFile.fromTreeUri(context, uri)) { "폴더를 열 수 없어요." }
    val intake = Intake()
    var count = 0
    fun visit(dir: DocumentFile, prefix: String) {
        for (file in dir.listFiles()) {
            require(++count <= 2400) { "하위 폴더와 파일이 너무 많아요. 더 작은 폴더를 선택해 주세요." }
            val name = safeSegment(file.name ?: error("이름 없는 항목이 있어요."))
            val path = validPath(prefix + name)
            if (excluded(path)) continue
            if (file.isDirectory) visit(file, "$path/")
            else {
                val stream = context.contentResolver.openInputStream(file.uri) ?: error("파일을 열 수 없어요.")
                stream.use { intake.read(path, it) }
            }
        }
    }
    visit(root, "")
    return intake.finish(root.name ?: "가져온 프로젝트", false)
}

internal fun fromDocument(context: Context, uri: Uri, allowMarkdown: Boolean): Imported {
    val name = DocumentFile.fromSingleUri(context, uri)?.name.orEmpty()
    val stream = context.contentResolver.openInputStream(uri) ?: error("선택한 파일을 읽을 수 없어요.")
    return stream.use {
        if (allowMarkdown && name.endsWith(".md", true)) {
            Imported(name.substringBeforeLast('.'), mapOf("SKILL.md" to it.bounded(Limits.SKILL_SIZE)))
        } else unzip(it, name.substringBeforeLast('.').ifBlank { "가져온 프로젝트" })
    }
}

internal data class GitHubSource(val source: String, val name: String, val archive: String, val path: String) {
    companion object {
        private val slug = Regex("[a-zA-Z0-9_][a-zA-Z0-9._-]{0,99}")

        fun parse(input: String): GitHubSource {
            val message = "https://github.com/소유자/저장소 형식의 공개 주소를 입력해 주세요."
            val source = input.trim().trimEnd('/')
            val uri = runCatching { URI(source) }.getOrNull() ?: throw IllegalArgumentException(message)
            require(source.length <= 512 && uri.scheme == "https" && uri.host == "github.com" &&
                uri.userInfo == null && uri.port == -1 && uri.query == null && uri.fragment == null) { message }
            val parts = uri.path.removePrefix("/").split('/')
            require(parts.size == 2 || (parts.size >= 4 && parts[2] in setOf("tree", "blob"))) { message }
            val owner = parts.first()
            val repo = parts[1].removeSuffix(".git")
            val ref = parts.getOrNull(3) ?: "HEAD"
            require(listOf(owner, repo, ref).all { slug.matches(it) }) { message }
            val inner = parts.drop(4)
            val folder = if (parts.getOrNull(2) == "blob") {
                require(inner.lastOrNull() == "SKILL.md") { "개별 파일은 SKILL.md만 가져올 수 있어요." }
                inner.dropLast(1)
            } else inner
            val path = folder.joinToString("/")
            if (folder.isNotEmpty()) validPath(path)
            return GitHubSource(source, folder.lastOrNull() ?: repo,
                "https://codeload.github.com/$owner/$repo/zip/$ref", path)
        }
    }

    fun download(): Imported {
        val request = Request.Builder().url(archive).header("User-Agent", "MobileWorkbench-Android").build()
        val client = OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .callTimeout(60, TimeUnit.SECONDS).build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "GitHub에서 가져오지 못했어요 (${response.code}). 공개 주소와 브랜치를 확인해 주세요." }
            val body = response.body ?: error("GitHub에서 받은 내용이 비어 있어요.")
            require(body.contentLength() <= 26L * 1024 * 1024) { "압축 파일이 너무 커요." }
            unzip(body.byteStream(), name, this)
        }
    }
}
