package dev.mobileworkbench.engine

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import dev.mobileworkbench.workspace.Workspaces
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private val workspace by lazy { Workspaces(temp.root) }
    private val root by lazy { workspace.create("한글 앱") }
    private val file by lazy { File(root, "index.html") }

    private fun tools(approve: suspend (Approval) -> Boolean) = ProjectTools(
        workspace, root, {}, approve, JSONArray(), { _, _ -> error("Unexpected tool") },
        { error("Command execution must not occur here") }
    )

    private fun args(path: String, body: String = "") = JSONObject().put("path", path).put("content", body)

    @Test fun guardAgainstPrivateDataAndTraversal() {
        listOf(".git/config", ".claude/settings.json", ".mcp.json", ".env.local", "a/../b",
            "/outside", "escape\\file", "a//b", "key.jks", "secret.pem", "dir/\u202ecfg").forEach { rel ->
            assertTrue(rel, runCatching { ProjectBoundary.resolve(root, rel) }.isFailure)
        }
        assertEquals(File(root, "src/한글.py"), ProjectBoundary.resolve(root, "src/한글.py"))
    }

    @Test fun linkIsRefusedWhereSupported() {
        val outside = temp.newFolder()
        if (runCatching { Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath()) }.isFailure) return
        assertTrue(runCatching { ProjectBoundary.resolve(root, "link/path") }.isFailure)
    }

    @Test fun writesRequireApprovalAndDetectConcurrentUserChanges() = runBlocking {
        val denied = tools { false }
        assertTrue(denied.call("write_file", args("index.html", "first")).getBoolean("isError"))
        assertFalse(file.exists())
        val accepted = tools { true }
        assertFalse(accepted.call("write_file", args("index.html", "first")).getBoolean("isError"))
        assertEquals("first", file.readText())
        assertEquals(listOf("index.html"), workspace.changes(root))
        val concurrent = tools {
            if (it.tool == "파일 변경") file.writeText("새 수정")
            true
        }
        assertTrue(concurrent.call("write_file", args("index.html", "second")).getBoolean("isError"))
        assertFalse(concurrent.call("read_file", args("index.html")).getBoolean("isError"))
        assertTrue(concurrent.call("write_file", args("index.html", "second")).getBoolean("isError"))
        assertEquals("새 수정", file.readText())
    }

    @Test fun approveSpecificEditOnly() = runBlocking {
        val approvals = mutableListOf<Approval>()
        val engine = tools { approvals.add(it); true }
        file.writeText("same same other")
        assertFalse(engine.call("read_file", args("index.html")).getBoolean("isError"))
        val replace = args("index.html").put("new", "new")
        assertTrue(engine.call("replace_text", replace.put("old", "same")).getBoolean("isError"))
        assertFalse(engine.call("replace_text", replace.put("old", "other")).getBoolean("isError"))
        assertEquals("same same new", file.readText())
        assertEquals(listOf("파일 읽기", "파일 변경"), approvals.map { it.tool })
    }

    @Test fun approvalIsTheCheckpointBoundary() = runBlocking {
        file.writeText("manual")
        val denied=tools{ false }
        denied.call("write_file",args("other.txt","denied"))
        assertEquals(listOf("index.html"),workspace.changes(root))
        val accepted=tools{ true }
        accepted.call("write_file",args("one.txt","one"))
        accepted.call("write_file",args("two.txt","two"))
        assertEquals(listOf("one.txt","two.txt"),workspace.changes(root))
    }

    @Test fun restrictCommandsAndMaskSecrets() = runBlocking {
        val engine = tools { true }
        assertTrue(engine.call("shell", JSONObject()).getBoolean("isError"))
        assertTrue(engine.call("delete_file", args("index.html")).getBoolean("isError"))
        file.writeText("password=test-placeholder\nsafe")
        val read = engine.call("read_file", args("index.html")).toString()
        assertFalse(read.contains("test-placeholder"))
        assertTrue(read.contains("safe"))
        assertTrue(engine.call("write_file", args("index.html", "changed")).getBoolean("isError"))
    }
}
