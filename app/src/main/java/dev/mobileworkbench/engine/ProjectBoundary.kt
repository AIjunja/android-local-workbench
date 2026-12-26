package dev.mobileworkbench.engine

import java.io.File
import dev.mobileworkbench.workspace.child
import dev.mobileworkbench.workspace.validPath
import dev.mobileworkbench.workspace.excluded
import dev.mobileworkbench.workspace.sourceFiles
import java.security.MessageDigest

internal object ProjectBoundary {
    const val maxFile = 2 * 1024 * 1024
    private val protectedNames = setOf(".kube", ".gitconfig", "google-services.json",
        "gradle.properties", "key.properties")
    fun validate(path: String) {
        validPath(path)
        require(!excluded(path) && path.split('/').none {
            it.lowercase() in protectedNames || it.substringAfterLast('.').lowercase() in setOf("kdbx", "pkcs12", "crt", "der")
        }) { "보호된 파일이나 프로젝트 밖의 폴더는 열 수 없어요." }
    }

    fun resolve(root: File, path: String): File {
        validate(path)
        return root.child(path)
    }

    fun files(root: File): Sequence<Pair<String, File>> = sourceFiles(root).asSequence()
        .filter { runCatching { validate(it.key) }.isSuccess }.map { it.key to it.value }
    fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun readText(file: File): String {
        require(file.isFile && file.length() <= maxFile) { "텍스트 파일이 없거나 2MB보다 커요" }
        val bytes = file.readBytes()
        require(bytes.none { it == 0.toByte() }) { "텍스트만 열 수 있어요" }
        return bytes.decodeToString(throwOnInvalidSequence = true)
    }
}

internal object EnginePrivacy {
    private val key = Regex("""(?i)(?:sk-(?:ant-)?[a-z0-9_-]{12,}|gh[pousr]_[a-z0-9_]{12,}|github_pat_[a-z0-9_]{12,}|bearer\s+[^\s"']+|(?:api[_-]?key|access[_-]?token|refresh[_-]?token|password|secret|authorization|cookie)["']?\s*[:=]\s*["']?[^\s"',}]+)""")
    private val privateKey = Regex("""(?s)-----BEGIN [^-]*PRIVATE KEY-----.*?(?:-----END [^-]*PRIVATE KEY-----|$)""")
    private val query = Regex("""(?i)https?://\S+\?(?=\S*(?:code|token|secret|state|signature)=)\S+""")
    fun mask(s: String) = privateKey.replace(key.replace(query.replace(s, "[보호된 주소]"), "[보호됨]"), "[비공개 키]")
}
