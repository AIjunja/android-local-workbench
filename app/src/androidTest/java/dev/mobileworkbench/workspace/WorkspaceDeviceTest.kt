package dev.mobileworkbench.workspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceDeviceTest {
    @Test fun writesArchivesAndRestoresOnAndroid() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val data = File(cache, "workspace-" + UUID.randomUUID())
        val work = Workspaces(data)
        val project = work.create("테스트 프로젝트", true)
        val page = project.child("index.html")
        val before = page.readUtf8()
        work.edit(project, "index.html", before, "<h1>파일 변경 확인</h1>")
        val reviewed = work.differences(project).single()
        assertEquals("수정", reviewed.type)
        work.restore(project, reviewed, page.readBytes())
        assertEquals(before, page.readUtf8())
        assertTrue(work.changes(project).isEmpty())
        work.skills(project).save(false, "check", "제목을 확인해 줘. \$ARGUMENTS")
        work.skills(project).save(true, "weekly", "요약해 줘.")
        val reloaded = Workspaces(data)
        assertEquals(listOf("check", "weekly"), reloaded.skillNames(project))
        assertTrue(reloaded.expandSkill(project, "/check 한글").contains("제목을 확인해 줘. 한글"))
        val zip = ByteArrayOutputStream()
        work.export(project, zip)
        val copy = work.importProject("사본", unzip(zip.toByteArray().inputStream()).projectFiles())
        assertEquals(before, copy.child("index.html").readUtf8())
        assertEquals(listOf("weekly"), work.skillNames(copy))
    }
}
