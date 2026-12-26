package dev.mobileworkbench.extra

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import dev.mobileworkbench.workspace.Workspaces
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ExtraDeviceTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun localMcpInitializesAndBlocksUnapprovedDeviceCalls() = runBlocking {
        val isolated = object : ContextWrapper(ctx) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("instrumentation." + name, mode)
        }
        val prefs = isolated.toolsPrefs()
        prefs.edit().clear().commit()
        try {
            assertEquals(0, Extras.listTools(isolated).length())
            prefs.edit().putBoolean("enabled", true).putBoolean(NativeTool.DEVICE.wire, true).commit()
            val tools = RpcSession(isolated, null).discover()
            assertEquals(listOf("device_info"), tools.map { it.name })
            val denied = Extras.callTool(isolated, "calculator_multiply", JSONObject().put("left", 123).put("right", 456))
            assertTrue(denied.getBoolean("isError"))
            val noExtraFields = Extras.callTool(isolated, "device_info", JSONObject().put("extra", true))
            assertTrue(noExtraFields.getBoolean("isError"))
        } finally {
            prefs.edit().clear().commit()
        }
        Unit
    }

    @Test fun mcpHeaderIsBoundToEndpointWithAndroidKeystore() {
        val token = UUID.randomUUID().toString()
        val remote = Remote.create("https://example.com/mcp", token)
        assertFalse(remote.sealedToken.contains(token))
        assertEquals(token, remote.credential())
        assertTrue(runCatching { remote.copy(url = "https://example.org/mcp").credential() }.isFailure)
    }

    @Test fun actualWorkManagerChecksAnExistingProjectWithoutChangingIt() {
        val dir = Workspaces(ctx).list().firstOrNull()
        assumeNotNull(dir)
        val plan = Plan(requireNotNull(dir).name, battery = false)
        try {
            Plans.schedule(ctx, plan)
            val started = android.os.SystemClock.elapsedRealtime()
            while (android.os.SystemClock.elapsedRealtime() - started < 25000 &&
                Plans.list(ctx).none { it.id == plan.id && it.done }) Thread.sleep(150)
            val actual = Plans.list(ctx).first { it.id == plan.id }
            assertEquals(1, actual.count)
            assertTrue(actual.lastSuccess)
            assertTrue(actual.history.single().contains("바뀐 파일"))
            assertFalse(actual.active)
        } finally { Plans.remove(ctx, plan) }
    }
}
