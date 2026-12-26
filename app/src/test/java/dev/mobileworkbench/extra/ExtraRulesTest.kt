package dev.mobileworkbench.extra

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetAddress

class ExtraRulesTest {
    @Test fun organizedCopiesGroupByExtensionCaseInsensitively() {
        assertEquals("이미지", category("사진.JPG"))
        assertEquals("문서", category("회의록.hwpx"))
        assertEquals("표", category("비용.csv"))
        assertEquals("기타", category("확장자없음"))
    }

    @Test fun koreanCalculatorOnlyExpandsAConfirmedBoundedExpression() {
        val requested = requireNotNull(Sum.from("계산기 앱을 열고 123 곱하기 456을 계산해줘."))
        assertEquals(listOf("C", "1", "2", "3", "×", "4", "5", "6", "="), requested.keys)
        assertEquals(56088L, requested.result)
        assertEquals(999998000001L, Sum(999999, 999999).result)
        for (bad in listOf("계산기", "-123 × 456", "1.23 × 456", "1000000×1", "12/3", "12*3+4"))
            assertNull(bad, Sum.from(bad))
    }

    @Test fun calculatorRequiresTheRightKeyAndVisibleNumber() {
        assertTrue(isCalculatorKey("×", "곱하기", ""))
        assertTrue(isCalculatorKey("7", "", "app:id/digit_7"))
        assertFalse(isCalculatorKey("7", "77", ""))
        assertFalse(isCalculatorKey("÷", "÷", "app:id/key"))
        assertTrue(calculatorResult("56,088", 56088))
        assertFalse(calculatorResult("123 × 456", 56088))
        assertFalse(calculatorResult("5,608", 56088))
    }

    @Test fun remoteAllowsOnlyCleanHttpsEndpoint() {
        assertEquals("example.org", endpoint("https://example.org/mcp").host)
        for (bad in listOf("http://example.org/mcp", "https://example.org:8443", "https://u:p@example.org/",
            "https://example.org/?token=abc", "https://127.0.0.1/mcp", "https://[::1]", "https://a.local")) {
            assertThrows(IllegalArgumentException::class.java) { endpoint(bad) }
        }
    }

    @Test fun rejectedAddressesCoverLoopbackPrivateAndReservedRanges() {
        listOf("0.0.0.0", "127.0.0.1", "192.168.0.5", "10.1.1.1", "169.254.1.1", "100.64.0.1",
            "172.31.0.1", "203.0.113.1", "fc00::1", "fe80::1", "::1", "ff02::1", "2001:db8::1").forEach {
            assertFalse(it, isPublicAddress(InetAddress.getByName(it)))
        }
        assertTrue(isPublicAddress(InetAddress.getByName("1.1.1.1")))
        assertTrue(isPublicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun inputNestingAndCredentialEchoAreLimited() {
        assertEquals("{}", safeObject("""{"name":"{}"}""").getString("name"))
        assertThrows(IllegalArgumentException::class.java) { safeObject("""{"a":""" + "[".repeat(33) + "]".repeat(33) + "}") }
        val output = redacted("Authorization: Bearer NotReal12345 password=Private123 secret=VeryPrivate")
        assertFalse(output.contains("NotReal12345"))
        assertFalse(output.contains("Private123"))
        assertFalse(output.contains("VeryPrivate"))
    }

    @Test fun schedulerRejectsShortIntervalsAndInvalidSkills() {
        assertThrows(IllegalArgumentException::class.java) { Plan("A", trigger = Trigger.INTERVAL, minutes = 14) }
        assertThrows(IllegalArgumentException::class.java) { Plan("A", trigger = Trigger.INTERVAL, minutes = 30, limit = 101) }
        assertThrows(IllegalArgumentException::class.java) { Plan("A", skill = "../escape") }
        assertNull(selectedProject(File("."), "../outside"))
        assertNull(selectedProject(File("."), ".staging"))
    }

    @Test fun planSurvivesSerializationAndRespectsPauseAndCap() {
        val p = Plan("테스트", "inspect", Trigger.INTERVAL, 15, 2, history = listOf("실행 기록"))
        assertEquals(p, Plan.parse(JSONObject(p.toJson().toString())))
        assertTrue(p.active)
        assertFalse(p.copy(paused = true).active)
        assertFalse(p.copy(count = 2).active)
    }

    @Test fun toolContractRequiresTwoIntegerArgumentsOnly() {
        val params = NativeTool.PRODUCT.asJson().getJSONObject("inputSchema")
        assertEquals(2, params.getJSONArray("required").length())
        assertFalse(params.getBoolean("additionalProperties"))
        assertEquals(999999, params.getJSONObject("properties").getJSONObject("left").getInt("maximum"))
    }
}
