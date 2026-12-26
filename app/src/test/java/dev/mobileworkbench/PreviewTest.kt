package dev.mobileworkbench

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.Socket
import java.net.URI
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import dev.mobileworkbench.engine.EnginePrivacy

class PreviewTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var server:LocalPreview
    private lateinit var root:File

    @Before fun init(){
        root=temp.newFolder("test")
        File(root,"index.html").writeText("<b>한 걸음</b>")
        File(root,"style.css").writeText("p{}")
        File(root,"password.txt").writeText("restricted")
        server=LocalPreview(root)
    }
    @After fun close(){server.close()}
    private fun code(url:String, verb:String="GET")=(URL(url).openConnection() as HttpURLConnection).run{
        requestMethod=verb
        connectTimeout=1500
        readTimeout=3000
        responseCode.also {disconnect()}
    }
    @Test fun liveContent() {
        assertTrue(server.url.startsWith("http://127.0.0.1:"))
        assertEquals("<b>한 걸음</b>",URL(server.url).readText())
        File(root,"index.html").writeText("changed")
        assertEquals("changed",URL(server.url).readText())
        assertEquals(200,code(server.url+"style.css?cache=1"))
        assertEquals(200,code(server.url,"HEAD"))
    }
    @Test fun localOnly() {
        val uri=URI(server.url)
        assertEquals(403,code("http://127.0.0.1:"+uri.port+"/"))
        assertEquals(403,code(server.url+"password.txt"))
        assertEquals(403,code(server.url+"%2e%2e/test/index.html"))
        assertEquals(404,code(server.url+"missing.js"))
        assertEquals(405,code(server.url,"POST"))
        Socket("127.0.0.1",uri.port).use { s ->
            s.getOutputStream().write(("GET "+uri.path+" HTTP/1.1\r\nHost: invalid.local\r\n\r\n").toByteArray())
            assertTrue(s.getInputStream().bufferedReader().readLine().contains("403"))
        }
    }
    @Test fun shutdown() {
        val url=server.url
        server.close()
        assertTrue(runCatching{code(url)}.isFailure)
    }
    @Test fun masking() {
        val masked=EnginePrivacy.mask("Cookie: abcdef\npassword=pass_test\nhttps://a.invalid/a?code=gone")
        assertFalse(masked.contains("abcdef"))
        assertFalse(masked.contains("pass_test"))
        assertFalse(masked.contains("gone"))
    }
}
