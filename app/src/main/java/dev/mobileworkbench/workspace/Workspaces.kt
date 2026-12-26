package dev.mobileworkbench.workspace

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Workspaces internal constructor(private val storage: File) {
    constructor(context: Context) : this(context.filesDir)

    private val projects get() = File(storage, "projects").ensureDirectory()
    private val metadata get() = File(storage, "workspace-info").ensureDirectory()
    val globalSkills get() = File(storage, "global-skills").ensureDirectory()

    fun list(): List<File> = projects.listFiles().orEmpty()
        .filter { !it.name.startsWith(".") && it.isDirectory && !Files.isSymbolicLink(it.toPath()) }
        .sortedWith(compareByDescending<File> { favorite(it) }.thenByDescending { it.lastModified() }.thenBy { it.name })

    private fun checked(dir: File): File {
        require(!dir.name.startsWith(".") && !Files.isSymbolicLink(dir.toPath()) &&
            dir.isDirectory && dir.canonicalFile.parentFile == projects.canonicalFile) { "이 프로젝트를 찾을 수 없어요." }
        return dir.canonicalFile
    }

    private fun info(dir: File) = metadata.child(checked(dir).name).ensureDirectory()
    private fun flag(dir: File) = File(info(dir), "favorite")

    fun favorite(dir: File) = flag(dir).isFile
    fun toggleFavorite(dir: File) = synchronized(lock) {
        val marker = flag(dir)
        check(if (marker.exists()) marker.delete() else marker.createNewFile()) { "즐겨찾기를 변경하지 못했어요." }
    }

    internal fun origin(dir: File) = File(info(dir), "github").takeIf { it.isFile }?.readUtf8(1024)

    fun create(name: String, starter: Boolean = false): File = importProject(
        name, if (starter) mapOf("index.html" to STARTER.toByteArray()) else emptyMap()
    )

    internal fun importProject(name: String, entries: Map<String, ByteArray>, source: String? = null): File = synchronized(lock) {
        val title = safeSegment(name.trim())
        require(title.length <= 56 && !title.startsWith(".") && !title.startsWith("-") &&
            title.all { it.isLetterOrDigit() || it in " ._()-" }) { "프로젝트 이름은 한글·영문·숫자·공백·._()-로 56자까지 입력해 주세요." }
        val target = projects.child(title)
        require(!target.exists()) { "같은 이름의 프로젝트가 있어요. 다른 이름으로 만들어 주세요." }
        val stage = File(projects, ".import-" + UUID.randomUUID()).ensureDirectory()
        try {
            require(entries.size <= Limits.COUNT && entries.values.sumOf { it.size.toLong() } <= Limits.TOTAL) {
                "프로젝트 한도는 800개, 24MB예요."
            }
            entries.forEach { (path, bytes) ->
                val file = stage.child(path)
                require(bytes.size <= Limits.FILE_SIZE && !file.exists()) { "파일이 겹치거나 2MB를 초과했어요." }
                file.parentFile!!.ensureDirectory()
                file.writeBytes(bytes)
            }
            check(stage.renameTo(target)) { "프로젝트를 만들지 못했어요. 저장 공간을 확인해 주세요." }
            if (source != null) File(info(target), "github").saveAtomically(source.toByteArray())
            checkpoint(target)
            target
        } finally {
            if (stage.exists()) stage.deleteRecursively()
        }
    }

    /** A new baseline is published only after every file has been copied. */
    fun checkpoint(dir: File) = synchronized(lock) {
        val base = info(dir)
        val pointer = File(base, "current")
        val old = snapshot(dir)
        val next = File(base, UUID.randomUUID().toString()).ensureDirectory()
        try {
            sourceFiles(checked(dir)).forEach { (path, file) ->
                file.copyTo(next.child(path))
            }
            pointer.saveAtomically(next.name.toByteArray())
        } catch (fault: Exception) {
            next.deleteRecursively()
            throw fault
        }
        if (old.exists() && old != next) old.deleteRecursively()
        Unit
    }

    private fun snapshot(dir: File): File {
        val base = info(dir)
        val pointer = File(base, "current")
        if (!pointer.exists()) return File(base, "uninitialized")
        val id = UUID.fromString(pointer.readUtf8(128)).toString()
        return base.child(id)
    }

    fun changes(dir: File): List<String> = differences(dir).map { it.relative }

    internal fun differences(dir: File): List<Change> = synchronized(lock) {
        val before = sourceFiles(snapshot(dir))
        val after = sourceFiles(checked(dir))
        (before.keys + after.keys).sorted().mapNotNull { key ->
            val a = before[key]
            val b = after[key]
            if (a != null && b != null && identical(a, b)) null else Change(key, a, b)
        }
    }

    internal fun restore(dir: File, change: Change, expectedCurrent: ByteArray?) = synchronized(lock) {
        val before = snapshot(dir).child(change.relative)
        val current = checked(dir).child(change.relative)
        require(before.takeIf { it.exists() } == change.previous && current.takeIf { it.exists() } == change.current &&
            (expectedCurrent == null || current.readBytes().contentEquals(expectedCurrent))) {
            "검토 후 내용이 달라졌어요. 다시 열어 확인해 주세요."
        }
        if (before.isFile) current.saveAtomically(before.readBytes())
        else check(current.isFile && current.delete()) { "추가된 파일을 되돌릴 수 없어요." }
        dir.setLastModified(System.currentTimeMillis())
        Unit
    }

    internal fun contents(dir: File, folder: String): List<File> {
        val base = checked(dir)
        val current = if (folder.isEmpty()) base else base.child(folder)
        return current.listFiles().orEmpty().filter {
            !excluded(it.name) && !Files.isSymbolicLink(it.toPath()) && (it.isDirectory || it.isFile)
        }.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    internal fun addFolder(dir: File, relative: String) {
        val file = checked(dir).child(relative)
        require(!file.exists() && file.mkdir()) { "폴더가 이미 있거나 만들 수 없어요." }
    }

    internal fun edit(dir: File, relative: String, expected: String?, content: String) = synchronized(lock) {
        val file = checked(dir).child(relative)
        val bytes = content.toByteArray()
        require(bytes.size <= Limits.EDIT_SIZE) { "편집할 수 있는 최대 크기는 256KB예요." }
        if (expected == null) require(!file.exists()) { "같은 이름의 파일이 있어요." }
        else require(file.isFile && file.readUtf8() == expected) { "편집 중 원본이 바뀌었어요. 다시 열어 주세요." }
        val all = sourceFiles(dir)
        require((expected != null || all.size < Limits.COUNT) &&
            all.values.sumOf { it.length() } - file.length() + bytes.size <= Limits.TOTAL) {
            "프로젝트 한도는 800개, 24MB예요."
        }
        file.saveAtomically(bytes)
        dir.setLastModified(System.currentTimeMillis())
        Unit
    }

    internal fun export(dir: File, stream: OutputStream) = synchronized(lock) {
        ZipOutputStream(stream.buffered()).use { out ->
            sourceFiles(checked(dir)).forEach { (path, file) ->
                out.putNextEntry(ZipEntry("${dir.name}/$path"))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
    }

    internal fun skills(dir: File) = SkillStore(checked(dir), globalSkills, metadata)
    fun skillNames(dir: File): List<String> = skills(dir).installed()
        .filter { it.reviewed }.map { it.name }.distinct().sorted()
    fun expandSkill(dir: File, prompt: String): String = if (prompt.trimStart().startsWith('/')) {
        skills(dir).expand(prompt)
    } else prompt

    private companion object {
        val lock = Any()
    }
}
