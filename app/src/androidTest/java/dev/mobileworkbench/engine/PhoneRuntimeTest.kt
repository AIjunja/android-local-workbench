package dev.mobileworkbench.engine

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import dev.mobileworkbench.MainActivity
import dev.mobileworkbench.workspace.Workspaces
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Explicit opt-in because this invokes the installed Termux. Uses only fixture files and local
 * commands, never calls the model, never changes an account, and never grants app permissions.
 */
@RunWith(AndroidJUnit4::class)
class PhoneRuntimeTest {
    @Test fun termuxWorker() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pocketRuntime") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(app.cacheDir, "runtime-" + UUID.randomUUID()).apply { mkdirs() }
        val ctx = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = fixture
        }
        val engine = TermuxEngine(ctx)
        assertTrue("Termux missing", engine.isInstalled())
        assertTrue("Termux RUN_COMMAND permission missing", engine.hasPermission())
        val workspace = Workspaces(ctx)
        val root = workspace.create("확인")
        File(root, "index.html").writeText("old\n")
        File(root, "실행.py").writeText("print('PYTHON_OK', 123*456)")
        File(root, "ok.js").writeText("console.log('NODE_OK', 123*456)")
        workspace.checkpoint(root)
        File(root, "index.html").writeText("PREVIEW_OK\n")

        ActivityScenario.launch(MainActivity::class.java).use {
            fun verify(kind: EngineKind, prompt: String, expected: String) = runBlocking {
                val events = mutableListOf<EngineEvent>()
                val watchdog = launch(Dispatchers.IO) { delay(100_000); engine.stop() }
                try {
                    engine.run(EngineRequest(kind, root, prompt), { update ->
                        events.add(update)
                        if (update.type == EventType.URL) {
                            val url = URI(update.text)
                            assertEquals("127.0.0.1", url.host)
                            Socket().use { s ->
                                s.connect(InetSocketAddress(url.host, url.port), 5000)
                                s.soTimeout = 5000
                                val query = "GET ${url.path} HTTP/1.0\r\nHost: ${url.authority}\r\n\r\n"
                                s.getOutputStream().write(query.toByteArray())
                                assertTrue(s.getInputStream().bufferedReader().readText().contains("PREVIEW_OK"))
                            }
                            engine.stop()
                        }
                    }, { true })
                } finally {
                    watchdog.cancel()
                    engine.stop()
                }
                assertFalse("$kind $events", events.any { it.type == EventType.ERROR })
                assertTrue("$kind $events", events.any { it.text.contains(expected) })
                if (kind != EngineKind.PYTHON_SERVER)
                    assertEquals(EventType.RESULT, events.last().type)
            }
            verify(EngineKind.PYTHON, "실행.py", "PYTHON_OK 56088")
            verify(EngineKind.NODE, "ok.js", "NODE_OK 56088")
            verify(EngineKind.GIT_DIFF, "", "+PREVIEW_OK")
            verify(EngineKind.PYTHON_SERVER, "", "http://127.0.0.1:")
        }
    }
}
