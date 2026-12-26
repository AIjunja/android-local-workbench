package dev.mobileworkbench.workspace

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal object Limits {
    const val FILE_SIZE = 2 * 1024 * 1024
    const val TOTAL = 24 * 1024 * 1024
    const val COUNT = 800
    const val SKILL_SIZE = 64 * 1024
    const val EDIT_SIZE = 256 * 1024
}

internal fun safeSegment(value: String): String {
    require(
        value.isNotBlank() && value != ".." && value != "." && value.length <= 120 &&
            value.trim() == value && value.toByteArray().size <= 240 &&
            value.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() ||
                it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' || it == '\u200e' || it == '\u200f' }
    ) { "이름에 사용할 수 없는 문자가 있거나 길이가 너무 길어요." }
    return value
}

internal fun validPath(relative: String): String {
    require(relative.length <= 240) { "폴더와 파일 이름을 합쳐 240자 안으로 줄여 주세요." }
    val parts = relative.split('/')
    require(parts.size <= 24) { "폴더가 너무 깊어요. 24단계까지 지원해요." }
    parts.forEach(::safeSegment)
    return relative
}

private val reserved = setOf(
    ".git", ".claude", ".ssh", ".aws", ".gnupg", ".config", ".vscode", ".idea", ".gradle",
    ".mcp.json", ".claude.json", ".credentials.json", "credentials.json", "secrets.json",
    "local.properties", ".npmrc", ".yarnrc", ".pypirc", ".netrc", ".git-credentials",
    ".kube", ".gitconfig", "google-services.json", "gradle.properties", "key.properties",
    "node_modules", "build", "dist", "__pycache__", ".venv", "venv", ".next", ".ds_store",
    "id_rsa", "id_ecdsa", "id_ed25519", "authorized_keys"
)

internal fun excluded(relative: String): Boolean = relative.lowercase().split('/').any { part ->
    part in reserved || part.startsWith(".env") || part.startsWith(".pc-tmp-") ||
        part.substringAfterLast('.', "") in privateExtensions
}

private val privateExtensions = setOf("pem", "p12", "pfx", "key", "jks", "keystore", "kdbx", "pkcs12", "crt", "der")

internal fun File.child(relative: String, allowReserved: Boolean = false): File {
    validPath(relative)
    require(allowReserved || !excluded(relative)) { "인증 정보나 자동 실행 설정은 이곳에서 사용할 수 없어요." }
    val root = canonicalFile
    var current = root
    for (part in relative.split('/')) {
        current = File(current, part)
        require(!Files.isSymbolicLink(current.toPath())) { "바로가기 파일은 지원하지 않아요." }
    }
    require(current.canonicalFile.path.startsWith(root.path + File.separator)) { "프로젝트 밖을 가리키는 경로예요." }
    return current
}

internal fun File.ensureDirectory(): File = apply {
    check(!Files.isSymbolicLink(toPath()) && (isDirectory || mkdirs())) { "폴더를 만들 수 없어요. 저장 공간을 확인해 주세요." }
}

internal fun File.saveAtomically(data: ByteArray) {
    val temp = File(parentFile!!.ensureDirectory(), ".pc-tmp-" + UUID.randomUUID())
    try {
        temp.outputStream().use { stream ->
            stream.write(data)
            stream.fd.sync()
        }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temp.delete()
    }
}

internal fun InputStream.bounded(maxBytes: Int): ByteArray {
    require(maxBytes >= 0) { "용량 한도를 초과했어요." }
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count == -1) break
        require(output.size() + count <= maxBytes) { "허용 용량을 초과했어요. 더 작은 파일을 선택해 주세요." }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

internal fun File.readUtf8(limit: Int = Limits.EDIT_SIZE): String {
    require(isFile && length() <= limit) { "최대 ${limit / 1024}KB 텍스트 파일만 열 수 있어요." }
    val bytes = inputStream().use { it.bounded(limit) }
    return utf8(bytes)
}

internal fun utf8(bytes: ByteArray): String {
    require(0.toByte() !in bytes) { "텍스트 파일만 편집할 수 있어요." }
    return try {
        StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        throw IllegalArgumentException("UTF-8 형식의 텍스트만 열 수 있어요.")
    }
}

internal fun sourceFiles(root: File): Map<String, File> {
    val result = sortedMapOf<String, File>()
    if (!root.exists()) return result
    var total = 0L
    root.walkTopDown().onEnter {
        !Files.isSymbolicLink(it.toPath()) && (it == root || !excluded(it.name))
    }.onFail { _, error -> throw error }.forEach {
        if (it.isFile && !excluded(it.name) && !Files.isSymbolicLink(it.toPath())) {
            val path = validPath(it.relativeTo(root).invariantSeparatorsPath)
            total += it.length()
            require(it.length() <= Limits.FILE_SIZE && total <= Limits.TOTAL && result.size < Limits.COUNT) {
                "한 프로젝트는 파일 800개, 총 24MB, 파일당 2MB까지 지원해요."
            }
            result[path] = it
        }
    }
    return result
}

internal data class Change(val relative: String, val previous: File?, val current: File?) {
    val type get() = when {
        previous == null -> "추가"
        current == null -> "삭제"
        else -> "수정"
    }
}

internal fun identical(left: File, right: File): Boolean {
    if (left.length() != right.length()) return false
    return left.inputStream().buffered().use { a ->
        right.inputStream().buffered().use { b ->
            val x = ByteArray(16384)
            val y = ByteArray(16384)
            while (true) {
                val size = a.read(x)
                if (size != b.read(y)) return false
                if (size == -1) break
                for (i in 0 until size) if (x[i] != y[i]) return false
            }
            true
        }
    }
}
