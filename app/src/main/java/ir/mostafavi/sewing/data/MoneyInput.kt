package ir.mostafavi.sewing.data

/** Parses non-negative toman amounts. Punctuation is treated as a grouping separator, never as a fraction. */
object MoneyInput {
    fun parseNonNegative(input: String): Long? {
        val normalized = buildString(input.length) {
            input.trim().forEach { ch ->
                when (ch) {
                    in '\u06F0'..'\u06F9' -> append(('0'.code + ch.code - '\u06F0'.code).toChar())
                    in '\u0660'..'\u0669' -> append(('0'.code + ch.code - '\u0660'.code).toChar())
                    else -> append(ch)
                }
            }
        }
        if (normalized.isBlank()) return 0L

        val separators = setOf(',', '.', '/', '،', '\u066C', '\u066B', '\u2044', ' ', '\u00A0')
        // Separators may appear between digits in any grouping style (for example 1.25.000).
        // Reject signs, letters, repeated separators, and separators at either end.
        if (normalized.first() in separators || normalized.last() in separators) return null
        for (index in normalized.indices) {
            val ch = normalized[index]
            if (ch in separators) {
                if (index == 0 || index == normalized.lastIndex ||
                    !normalized[index - 1].isDigit() || !normalized[index + 1].isDigit()
                ) return null
            } else if (!ch.isDigit()) {
                return null
            }
        }
        return normalized.filterNot { it in separators }.toLongOrNull()?.takeIf { it >= 0L }
    }
}
