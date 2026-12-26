package dev.mobileworkbench.workspace

internal data class DiffRow(val marker: String, val line: String, val index: Int = -1)

internal fun compareLines(before: String?, after: String?): List<DiffRow> {
    val left = before?.split('\n').orEmpty()
    val right = after?.split('\n').orEmpty()
    val rows = mutableListOf<DiffRow>()
    var prefix = 0
    while (prefix < minOf(left.size, right.size) && left[prefix] == right[prefix]) prefix++
    var suffix = 0
    while (suffix + prefix < minOf(left.size, right.size) &&
        left[left.lastIndex - suffix] == right[right.lastIndex - suffix]) suffix++
    val a = left.subList(prefix, left.size - suffix)
    val b = right.subList(prefix, right.size - suffix)
    if (prefix > 2) rows.add(DiffRow("…", "앞 ${prefix - 2}줄 생략"))
    for (i in maxOf(0, prefix - 2) until prefix) rows.add(DiffRow(" ", right[i], i + 1))

    // Keep comparisons bounded even when a generated or minified file is replaced wholesale.
    if (a.size.toLong() * b.size > 500_000L || maxOf(a.size, b.size) > 2500) {
        a.take(300).forEachIndexed { i, line -> rows.add(DiffRow("-", line, prefix + i + 1)) }
        if (a.size > 300) rows.add(DiffRow("…", "삭제 ${a.size - 300}줄 생략"))
        b.take(300).forEachIndexed { i, line -> rows.add(DiffRow("+", line, prefix + i + 1)) }
        if (b.size > 300) rows.add(DiffRow("…", "추가 ${b.size - 300}줄 생략"))
    } else {
        val lengths = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) {
            for (j in b.indices.reversed()) {
                lengths[i][j] = if (a[i] == b[j]) 1 + lengths[i + 1][j + 1]
                    else maxOf(lengths[i + 1][j], lengths[i][j + 1])
            }
        }
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            if (i < a.size && j < b.size && a[i] == b[j]) {
                rows.add(DiffRow(" ", b[j], prefix + j + 1))
                i++; j++
            } else if (j == b.size || i < a.size && lengths[i + 1][j] >= lengths[i][j + 1]) {
                rows.add(DiffRow("-", a[i], prefix + i + 1))
                i++
            } else {
                rows.add(DiffRow("+", b[j], prefix + j + 1))
                j++
            }
        }
    }
    for (i in right.size - suffix until right.size - suffix + minOf(suffix, 2)) {
        rows.add(DiffRow(" ", right[i], i + 1))
    }
    if (suffix > 2) rows.add(DiffRow("…", "뒤 ${suffix - 2}줄 생략"))
    return rows
}
