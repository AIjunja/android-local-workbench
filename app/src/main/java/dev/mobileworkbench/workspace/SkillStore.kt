package dev.mobileworkbench.workspace

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

internal data class SkillDraft(
    val name: String,
    val body: String,
    val raw: String = "",
    val requested: String = "",
    val dependencies: List<String> = emptyList(),
    val imported: Boolean = false
)

internal data class InstalledSkill(
    val name: String, val global: Boolean, val reviewed: Boolean,
    val description: String, val version: String
)

private val validId = Regex("[a-z][a-z0-9-]{0,63}")
private val automatic = Regex("""!\s*`|(?:`{3,}|~{3,})\s*!""")
private val nameField = Regex("""(?m)^name\s*:\s*([^\n]+)""")
private val sensitiveField = Regex("""(?im)^(allowed-tools|hooks|shell|context|model|agent|dependencies|mcp(?:-servers)?)[ \t]*:[^\n]*(?:\n[ \t]+[^\n]*)*""")

internal fun parseSkill(input: String, fallback: String, files: List<String> = emptyList()): SkillDraft {
    val raw = input.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    val lines = raw.lines()
    val end = if (lines.firstOrNull()?.trim() == "---") {
        val close = lines.drop(1).indexOfFirst { it.trim() == "---" }
        require(close >= 0) { "SKILL.md 앞부분의 설정을 ---로 닫아 주세요." }
        close + 1
    } else -1
    val header = lines.take(maxOf(end, 0)).joinToString("\n")
    val body = lines.drop(end + 1).joinToString("\n").trim()
    val name = nameField.find(header)?.groupValues?.get(1)?.trim(' ', '\'', '"') ?: fallback
    return SkillDraft(
        name, body, raw, sensitiveField.findAll(header).joinToString("\n") { it.value },
        files, true
    )
}

private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

internal class SkillStore(private val project: File, private val globalDir: File, private val meta: File) {
    fun draftPaths(): List<String> = sourceFiles(project).keys.filter { it.substringAfterLast('/') == "SKILL.md" }

    fun draft(path: String): SkillDraft {
        require(path.substringAfterLast('/') == "SKILL.md") { "SKILL.md 파일을 선택해 주세요." }
        val parent = path.substringBeforeLast('/', "")
        val prefix = if (parent.isBlank()) "" else "$parent/"
        val contents = project.child(path).readUtf8(Limits.SKILL_SIZE)
        val accompanying = sourceFiles(project).keys.filter { it.startsWith(prefix) && it != path }
        return parseSkill(contents, parent.substringAfterLast('/').ifBlank { project.name },
            accompanying.map { it.removePrefix(prefix) })
    }

    private fun root(global: Boolean): File = if (global) globalDir else project.child(".claude/skills", true)
    private fun entry(global: Boolean, name: String): File {
        require(validId.matches(name)) { "이름은 영문 소문자로 시작하고 소문자·숫자·-만 64자까지 쓸 수 있어요." }
        return root(global).child("$name/SKILL.md", true)
    }
    private fun approval(global: Boolean, name: String): File {
        val scope = if (global) ".global-skill-approvals" else "${project.name}/skill-approvals"
        return meta.child("$scope/$name", true)
    }

    private fun safeBody(body: String) {
        require(body.isNotBlank()) { "스킬이 할 일을 적어 주세요." }
        require(!body.startsWith("---") && !automatic.containsMatchIn(body)) {
            "자동 실행 명령이나 추가 설정을 지우고 지시문만 남겨 주세요."
        }
        require(body.none { it == '\u0000' || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) {
            "내용에 표시할 수 없는 제어 문자가 있어요."
        }
    }

    fun installed(): List<InstalledSkill> = listOf(false, true).flatMap { global ->
        root(global).listFiles().orEmpty().sortedBy { it.name }.mapNotNull { dir ->
            if (!validId.matches(dir.name) || Files.isSymbolicLink(dir.toPath())) return@mapNotNull null
            runCatching {
                val text = entry(global, dir.name).readUtf8(Limits.SKILL_SIZE)
                val version = digest(text.toByteArray())
                val reviewed = approval(global, dir.name).let { it.isFile && it.readUtf8(128) == version }
                val body = parseSkill(text, dir.name).body
                InstalledSkill(dir.name, global, reviewed, body.lineSequence().firstOrNull().orEmpty().take(100), version)
            }.getOrNull()
        }
    }

    fun read(item: InstalledSkill): SkillDraft {
        val text = entry(item.global, item.name).readUtf8(Limits.SKILL_SIZE)
        require(digest(text.toByteArray()) == item.version) { "내용이 바뀌었어요. 다시 열어 확인해 주세요." }
        return parseSkill(text, item.name).copy(name = item.name, imported = !item.reviewed)
    }

    fun save(global: Boolean, name: String, content: String, existing: InstalledSkill? = null) {
        val file = entry(global, name)
        if (existing == null) require(!file.exists()) { "같은 이름의 스킬이 있어요. 기존 스킬을 편집하거나 다른 이름으로 저장해 주세요." }
        else {
            require(existing.name == name && existing.global == global)
            read(existing)
        }
        val body = content.trim()
        safeBody(body)
        val bytes = "---\nname: $name\ndescription: Run $name on explicit request\ndisable-model-invocation: true\n---\n\n$body\n".toByteArray()
        require(bytes.size <= Limits.SKILL_SIZE) { "SKILL.md는 64KB까지 저장할 수 있어요." }
        file.saveAtomically(bytes)
        approval(global, name).saveAtomically(digest(bytes).toByteArray())
    }

    fun remove(item: InstalledSkill) {
        read(item)
        val file = entry(item.global, item.name)
        check(file.delete()) { "스킬을 삭제하지 못했어요." }
        approval(item.global, item.name).delete()
        if (file.parentFile?.list()?.isEmpty() == true) file.parentFile?.delete()
    }

    fun expand(prompt: String): String {
        val token = prompt.trimStart().takeWhile { !it.isWhitespace() }
        if (!token.startsWith("/")) return prompt
        val name = token.drop(1)
        if (!validId.matches(name)) return prompt
        val scope = listOf(false, true).firstOrNull { entry(it, name).isFile } ?: return prompt
        val text = entry(scope, name).readUtf8(Limits.SKILL_SIZE)
        val marker = approval(scope, name)
        require(marker.isFile && marker.readUtf8(128) == digest(text.toByteArray())) {
            "스킬 관리에서 /$name 내용을 먼저 확인하고 저장해 주세요."
        }
        val body = parseSkill(text, name).body
        safeBody(body)
        val arguments = prompt.trimStart().drop(token.length).trim()
        return buildString {
            append("사용자가 직접 선택한 스킬 /$name 의 지시문입니다. 파일과 도구의 권한 및 승인 규칙을 그대로 지켜 주세요.\n\n")
            append(body.replace("\$ARGUMENTS", arguments))
            if (arguments.isNotEmpty() && "\$ARGUMENTS" !in body) append("\n\n사용자 요청\n$arguments")
        }
    }
}
