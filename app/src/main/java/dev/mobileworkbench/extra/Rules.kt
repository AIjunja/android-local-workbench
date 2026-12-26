package dev.mobileworkbench.extra

import java.io.File
import java.net.InetAddress
import java.util.Locale

internal data class Sum(val left: Int, val right: Int) {
    init { require(left in 0..999999 && right in 0..999999) }
    val result get() = left.toLong() * right
    val label get() = "$left × $right"
    val keys get() = listOf("C") + (left.toString() + "×" + right + "=").map { it.toString() }

    companion object {
        fun from(prompt: String): Sum? {
            val match = Regex("""(?<![0-9.,+-])([0-9]{1,6})\s*(?:곱하기|[×xX*])\s*([0-9]{1,6})(?![0-9.,])""")
                .find(prompt.take(300)) ?: return null
            val remainder = prompt.removeRange(match.range)
            if (remainder.any { it.isDigit() || it in "+-*/×÷−" }) return null
            return Sum(match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }
    }
}

internal fun isCalculatorKey(key: String, text: String, id: String): Boolean {
    val value = text.trim().lowercase(Locale.ROOT)
    val resource = id.substringAfterLast('/').lowercase(Locale.ROOT)
    val allowed = when (key) {
        "C" -> value in setOf("c", "ac", "clear", "모두 지우기", "전체 지우기", "지우기", "clear all") ||
            resource in setOf("clr", "calc_keypad_btn_clr", "clear", "button_clear")
        "×" -> value in setOf("×", "x", "*", "곱하기", "곱셈", "multiply", "times") ||
            resource in setOf("op_mul", "calc_keypad_btn_mul", "multiply")
        "=" -> value in setOf("=", "은", "결과", "계산", "equals", "equal", "같음") ||
            resource in setOf("eq", "calc_keypad_btn_equal", "equals")
        else -> key.length == 1 && key[0] in '0'..'9' &&
            (value == key || resource in setOf("digit_$key", "calc_keypad_btn_$key", "button$key"))
    }
    return allowed
}

internal fun calculatorResult(text: String, expected: Long): Boolean {
    val digits = text.replace(",", "").replace(" ", "").replace("\u00a0", "").trim().removePrefix("=")
    return digits == expected.toString()
}

internal fun safeSkillName(s: String) = s.matches(Regex("""[a-z][a-z0-9-]{0,63}"""))

/** Access only immediate project directories and regular files. Never follow a symlink. */
internal fun selectedProject(filesDir: File, name: String): File? {
    if (name.isBlank() || name.startsWith(".") || name.any { it == '/' || it == '\\' || it.isISOControl() }) return null
    val projects = File(filesDir.canonicalFile, "projects")
    if (projects.canonicalFile != projects) return null
    val folder = File(projects, name)
    return folder.takeIf { it.isDirectory && it.canonicalFile == it }
}

internal fun isPublicAddress(ip: InetAddress): Boolean {
    if (ip.isAnyLocalAddress || ip.isLinkLocalAddress || ip.isLoopbackAddress || ip.isSiteLocalAddress || ip.isMulticastAddress)
        return false
    val b = ip.address.map { it.toInt() and 255 }
    return when (b.size) {
        4 -> when (b[0]) {
            0, 10, 127, in 224..255 -> false
            100 -> b[1] !in 64..127
            169 -> b[1] != 254
            172 -> b[1] !in 16..31
            192 -> b[1] != 168 && !(b[1] == 0 && b[2] in setOf(0,2)) && !(b[1] == 88 && b[2] == 99)
            198 -> b[1] !in setOf(18, 19) && !(b[1] == 51 && b[2] == 100)
            203 -> b[1] != 0 || b[2] != 113
            else -> true
        }
        16 -> b[0] in 0x20..0x3f &&
            !(b[0] == 0x20 && (b[1] == 2 || b[1] == 1 && (b[2] < 2 || b[2] == 13 && b[3] == 184)))
        else -> false
    }
}

internal fun redacted(text: String): String = text.take(4000)
    .replace(Regex("""(?i)\b(bearer\s+|sk-|gh[pousr]_|eyJ)[a-zA-Z0-9+/=_\-.]{5,}"""), "•••")
    .replace(Regex("""(?i)(authorization|token|password|secret|api[_-]?key)[\s"'=:]+[^\s,;&]+"""), "$1 •••")
    .replace(Regex("""[\p{Cf}&&[^\n]]"""), "")
