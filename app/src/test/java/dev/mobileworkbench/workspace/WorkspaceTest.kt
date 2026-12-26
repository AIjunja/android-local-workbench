package dev.mobileworkbench.workspace

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceTest {
    @get:Rule val temp = TemporaryFolder()
    private val repository get() = Workspaces(temp.root)

    @Test fun starterIsOfflineAndPersisted() {
        val first = repository.create("주말 일정", true)
        val body = first.child("index.html").readUtf8()
        assertTrue(body.contains("오늘 해볼 일"))
        assertTrue(body.contains("<script>"))
        assertFalse(body.contains("https://"))
        val second = repository.create("회의록")
        assertTrue(repository.changes(first).isEmpty())
        assertEquals(2, repository.list().size)
        repository.toggleFavorite(first)
        assertTrue(repository.favorite(first))
        assertFalse(repository.favorite(second))
        assertEquals(first, repository.list().first())
        repository.toggleFavorite(first)
        assertFalse(repository.favorite(first))
        assertThrows(IllegalArgumentException::class.java) { repository.create("주말 일정") }
    }

    @Test fun editDiffAndRestoreAreBoundToTheReviewedVersion() {
        val project = repository.create("example")
        repository.addFolder(project, "src")
        repository.edit(project, "src/main.py", null, "print('A')\n")
        assertEquals(listOf("src/main.py"), repository.changes(project))
        repository.checkpoint(project)
        repository.edit(project, "src/main.py", "print('A')\n", "print('B')\n")
        val change = repository.differences(project).single()
        assertEquals("수정", change.type)
        assertThrows(IllegalArgumentException::class.java) {
            repository.edit(project, "src/main.py", "print('A')\n", "stale")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.restore(project, change, "stale".toByteArray())
        }
        repository.restore(project, change, change.current!!.readBytes())
        assertTrue(repository.changes(project).isEmpty())
        assertEquals("print('A')\n", project.child("src/main.py").readUtf8())
    }

    @Test fun addedAndRemovedFilesAreReversible() {
        val project = repository.create("history")
        repository.edit(project, "note.md", null, "abc")
        val created = repository.differences(project).single()
        repository.restore(project, created, "abc".toByteArray())
        assertFalse(File(project, "note.md").exists())
        repository.edit(project, "note.md", null, "다시 저장")
        repository.checkpoint(project)
        File(project, "note.md").delete()
        val removed = repository.differences(project).single()
        assertEquals("삭제", removed.type)
        repository.restore(project, removed, null)
        assertEquals("다시 저장", File(project, "note.md").readText())
    }

    @Test fun staleBaselineDoesNotUndoAnInterveningCheckpoint() {
        val project = repository.create("restore")
        repository.edit(project, "x", null, "A")
        repository.checkpoint(project)
        repository.edit(project, "x", "A", "B")
        val original = repository.differences(project).single()
        repository.checkpoint(project)
        assertThrows(IllegalArgumentException::class.java) { repository.restore(project, original, "B".toByteArray()) }
        assertEquals("B", project.child("x").readText())
    }

    @Test fun trustBoundariesAreEnforcedForAllFileWrites() {
        val a = repository.create("one")
        for (path in listOf("../elsewhere", "file/../file", "src//file", "C:\\data", "/etc/file", "foo\\bar",
            "index\u0000.html", "name\u202ehtml", ".env.production", ".git/config", "a/.mcp.json", "key.pem",
            ".claude/settings.json", ".ssh/config", ".npmrc", "secrets.json", "node_modules/a")) {
            assertThrows(path, IllegalArgumentException::class.java) { repository.edit(a, path, null, "blocked") }
        }
        assertThrows(IllegalArgumentException::class.java) { repository.create("../bad") }
        assertThrows(IllegalArgumentException::class.java) { repository.checkpoint(temp.root) }
        assertThrows(IllegalArgumentException::class.java) { repository.edit(a, "large", null, "A".repeat(Limits.EDIT_SIZE + 1)) }
        assertTrue(repository.contents(a, "").isEmpty())
    }

    @Test fun blockedArchivesNeverPopulateTheProject() {
        val invalid = archive("bundle/a.txt" to "valid", "../denied" to "bad")
        assertThrows(IllegalArgumentException::class.java) { unzip(invalid) }
        val huge = archive("too.txt" to "a".repeat(Limits.FILE_SIZE + 1))
        assertThrows(IllegalArgumentException::class.java) { unzip(huge) }
        val input = Intake()
        input.read("same", "a".byteInputStream())
        assertThrows(IllegalArgumentException::class.java) { input.read("same", "b".byteInputStream()) }
        assertTrue(repository.list().isEmpty())
    }

    @Test fun zipImportExportAndRuleReview() {
        val archive = archive("export/index.html" to "한글 텍스트", "export/a/style.css" to "body{}", "export/CLAUDE.md" to "check",
            "export/.git/config" to "ignore", "export/.claude/skills/foo/SKILL.md" to "ignore", "export/.mcp.json" to "ignore",
            "export/.env" to "ignore")
        val incoming = unzip(archive)
        assertEquals("export", incoming.title)
        assertEquals(setOf("CLAUDE.md.review.txt", "a/style.css", "index.html"), incoming.projectFiles().keys)
        val project = repository.importProject("fromzip", incoming.projectFiles())
        repository.skills(project).save(false, "first", "검토")
        assertTrue(repository.changes(project).isEmpty())
        val out = ByteArrayOutputStream()
        repository.export(project, out)
        val exported = unzip(out.toByteArray().inputStream())
        assertEquals(incoming.projectFiles().keys, exported.items.keys)
        assertEquals("한글 텍스트", utf8(exported.items.getValue("index.html")))
    }

    @Test fun onlyPublicGithubAddressesCanBeUsed() {
        val source = GitHubSource.parse("https://github.com/example/repo.git")
        assertEquals("https://codeload.github.com/example/repo/zip/HEAD", source.archive)
        val folder = GitHubSource.parse("https://github.com/example/repo/blob/main/skills/demo/SKILL.md")
        assertEquals("skills/demo", folder.path)
        val imported = unzip(archive("repo-main/skills/demo/SKILL.md" to "본문", "repo-main/package.json" to "{}"), github = folder)
        assertEquals(listOf("SKILL.md"), imported.skillPaths())
        assertEquals("demo", imported.title)
        for (url in listOf("https://example.org/owner/repo", "http://github.com/a/b",
            "https://token@github.com/a/b", "https://github.com/a/b?key=value", "https://github.com/a/b/tree/main/..")) {
            assertThrows(IllegalArgumentException::class.java) { GitHubSource.parse(url) }
        }
    }

    @Test fun zipRoundTripPreservesSingleNestedSourceRoot() {
        val project = repository.create("source")
        repository.edit(project, "src/deep/file.txt", null, "only file")
        val bytes = ByteArrayOutputStream()
        repository.export(project, bytes)
        val imported = unzip(bytes.toByteArray().inputStream())
        assertEquals("source", imported.title)
        assertEquals(setOf("src/deep/file.txt"), imported.projectFiles().keys)
    }

    @Test fun lineDiffShowsInsertionsDeletionsAndUnchangedLines() {
        val lines = compareLines("a\nb\nc\nd", "a\nB\nc\nd\nz")
        assertEquals(listOf("b"), lines.filter { it.marker == "-" }.map { it.line })
        assertEquals(listOf("B", "z"), lines.filter { it.marker == "+" }.map { it.line })
        assertTrue(lines.any { it.marker == " " && it.line == "c" })
        assertTrue(compareLines("a\n".repeat(4000), "b\n".repeat(4000)).size < 610)
        assertEquals("+", compareLines(null, "a").single().marker)
        assertEquals("-", compareLines("a", null).single().marker)
    }

    @Test fun reviewedSkillOnlyExpandsOnExplicitInvocationAndIsScoped() {
        val first = repository.create("a")
        val second = repository.create("b")
        val store = repository.skills(first)
        store.save(true, "review", "공통 규칙")
        store.save(false, "review", "검토 내용 \$ARGUMENTS")
        assertEquals(listOf("review"), repository.skillNames(first))
        assertEquals("review", repository.expandSkill(first, "review"))
        assertEquals("/other", repository.expandSkill(first, "/other"))
        assertTrue(repository.expandSkill(first, "/review 첫 파일").contains("검토 내용 첫 파일"))
        assertTrue(repository.expandSkill(second, "/review").contains("공통 규칙"))
        val projectSkill = store.installed().single { !it.global }
        store.save(false, "review", "바뀐 규칙", projectSkill)
        assertTrue(repository.expandSkill(first, "/review").contains("바뀐 규칙"))
        assertThrows(IllegalArgumentException::class.java) { store.remove(projectSkill) }
        store.remove(store.installed().first { !it.global })
        assertTrue(repository.expandSkill(first, "/review").contains("공통 규칙"))
    }

    @Test fun importedSkillGetsNoImplicitPermissionsOrScriptFiles() {
        val project = repository.create("skills")
        val store = repository.skills(project)
        val raw = "---\nname: helper\nallowed-tools: Bash\nhooks: []\n---\n\n텍스트만 검토"
        val archive = unzip(archive("bundle/SKILL.md" to raw, "bundle/run.sh" to "ignore"))
        val draft = archive.skill(archive.skillPaths().single())
        assertEquals("helper", draft.name)
        assertTrue(draft.requested.contains("Bash"))
        assertEquals(listOf("run.sh"), draft.dependencies)
        assertTrue(repository.skillNames(project).isEmpty())
        store.save(false, draft.name, draft.body)
        val skill = File(project, ".claude/skills/helper/SKILL.md")
        assertTrue(skill.readText().contains("disable-model-invocation: true"))
        assertFalse(skill.readText().contains("allowed-tools"))
        assertFalse(File(skill.parent, "run.sh").exists())
        skill.appendText("\n수정")
        assertThrows(IllegalArgumentException::class.java) { repository.expandSkill(project, "/helper") }
        assertFalse(store.installed().single().reviewed)
    }

    @Test fun dynamicShellAndMetadataAreRejectedAtSaveTime() {
        val store = repository.skills(repository.create("safe"))
        for (value in listOf("!`echo hi`", "```!\necho hi\n```", "~~~!\nhi\n~~~", "---\nallowed-tools: Bash\n---", "\u202ehi")) {
            assertThrows(IllegalArgumentException::class.java) { store.save(false, "unsafe", value) }
        }
        assertThrows(IllegalArgumentException::class.java) { store.save(false, "../foo", "content") }
        assertTrue(store.installed().isEmpty())
    }

    @Test fun projectDraftNeedsSeparateReviewBeforeUse() {
        val project = repository.create("drafts")
        val store = repository.skills(project)
        val path = "drafts/report/SKILL.md"
        repository.edit(project, path, null, "---\nallowed-tools:\n  - Bash\n---\n한 문장으로 요약해 줘.")
        assertEquals(listOf(path), store.draftPaths())
        assertEquals("/report", repository.expandSkill(project, "/report"))
        val draft = store.draft(path)
        assertTrue(draft.requested.contains("Bash"))
        assertTrue(draft.imported)
        store.save(false, draft.name, draft.body)
        assertTrue(repository.expandSkill(project, "/report").contains("한 문장으로 요약해 줘."))
        assertEquals(listOf(path), store.draftPaths())
    }

    private fun archive(vararg data: Pair<String, String>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            data.forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(out.toByteArray())
    }
}
