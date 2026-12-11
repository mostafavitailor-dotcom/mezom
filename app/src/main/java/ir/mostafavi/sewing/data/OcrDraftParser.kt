package ir.mostafavi.sewing.data

/** Conservative extraction of common fields from OCR text; every value requires user review. */
data class OcrDraftSuggestions(
    val phone: String = "",
    val dueDateJalali: String = "",
    val wageToman: String = ""
)

object OcrDraftParser {
    fun parse(text: String): OcrDraftSuggestions {
        val normalized = text.map { ch ->
            when (ch) {
                in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
                in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
                '٬', '،' -> ','
                else -> ch
            }
        }.joinToString("")

        // Keep separators inside a phone candidate, rather than deleting every separator
        // in the whole OCR document (which could accidentally join adjacent numbers).
        val phoneCandidate = Regex("(?<!\\d)(09(?:[\\s-]?\\d){9})(?!\\d)")
            .find(normalized)?.value.orEmpty()
        val phone = normalizePhone(phoneCandidate)

        val dateCandidate = Regex("(?<!\\d)(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})(?!\\d)")
            .find(normalized)?.value.orEmpty()
        val date = JalaliDate.normalize(dateCandidate).orEmpty()

        val amountMatch = Regex("(?i)(\\d[\\d,]*)(?:\\s*)(?:تومان|تومن)").find(normalized)
        val amount = amountMatch?.groupValues?.getOrNull(1)
            ?.replace(",", "")
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?.toString().orEmpty()

        return OcrDraftSuggestions(phone = phone, dueDateJalali = date, wageToman = amount)
    }

    /** Canonical form used to compare phone numbers written with different digit scripts. */
    fun normalizePhone(value: String): String {
        val digits = value.map { ch ->
            when (ch) {
                in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
                in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
                else -> ch
            }
        }.filter { it.isDigit() }.joinToString("")
        return when {
            digits.startsWith("0098") && digits.length == 14 -> "0" + digits.drop(4)
            digits.startsWith("98") && digits.length == 12 -> "0" + digits.drop(2)
            digits.startsWith("9") && digits.length == 10 -> "0$digits"
            else -> digits
        }
    }
}
