package ir.mostafavi.sewing.data

/** Parser for non-negative toman amounts with Persian/Arabic digits and common grouping separators. */
object MoneyInput {
    fun parseNonNegative(input: String): Long? {
        val normalized = buildString(input.length) {
            input.trim().forEach { ch ->
                when (ch) {
                    in '\\u06f0'..'\\u06f9' -> append(('0'.code + ch.code - '\\u06f0'.code).toChar())
                    in '\\u0660'..'\\u0669' -> append(('0'.code + ch.code - '\\u0660'.code).toChar())
                    '\\u066c', '\\u066b', ',', '.', '/', '،', '\\u2044', ' ' -> append(ch)
                    else -> append(ch)
                }
            }
        }
        if (normalized.isBlank()) return 0L
        // Separators are grouping marks, not decimal points: every group after the first must have 3 digits.
        val groups = normalized.split(',', '.', '/', '،', '\\u066c', '\\u066b', '\\u2044', ' ')
        if (groups.any { it.isEmpty() || it.any { c -> !c.isDigit() } }) return null
        if (groups.size > 1 && groups.drop(1).any { it.length != 3 }) return null
        return groups.joinToString("").toLongOrNull()?.takeIf { it >= 0L }
    }
}
