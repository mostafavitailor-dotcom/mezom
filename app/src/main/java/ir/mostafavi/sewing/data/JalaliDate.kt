package ir.mostafavi.sewing.data

import com.ibm.icu.util.Calendar
import com.ibm.icu.util.PersianCalendar
import java.util.Locale

/** Strict Jalali date validation for yyyy/MM/dd, including Esfand in leap years. */
object JalaliDate {
    private val breaks = intArrayOf(-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178)

    fun normalize(input: String): String? {
        val digits = input.trim().map { ch ->
            when (ch) {
                in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
                in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
                else -> ch
            }
        }.joinToString("")
        val match = Regex("^(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})$").matchEntire(digits) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (year < 1300 || year > 1500 || month !in 1..12) return null
        val maxDay = when (month) {
            in 1..6 -> 31
            in 7..11 -> 30
            else -> if (isLeapYear(year)) 30 else 29
        }
        if (day !in 1..maxDay) return null
        return String.format(Locale.ROOT, "%04d/%02d/%02d", year, month, day)
    }

    /** Converts a validated Jalali yyyy/MM/dd date to epoch millis. */
    fun toEpochMillis(input: String): Long? {
        val normalized = normalize(input) ?: return null
        val parts = normalized.split("/").map { it.toInt() }
        return runCatching {
            PersianCalendar().apply {
                clear()
                set(Calendar.YEAR, parts[0])
                set(Calendar.MONTH, parts[1] - 1)
                set(Calendar.DAY_OF_MONTH, parts[2])
                set(Calendar.HOUR_OF_DAY, 12)
            }.timeInMillis
        }.getOrNull()
    }

    /** Adds calendar days to a Jalali date and returns yyyy/MM/dd. */
    fun shiftDays(input: String, days: Int): String? {
        val normalized = normalize(input) ?: return null
        val parts = normalized.split("/").map { it.toInt() }
        return runCatching {
            PersianCalendar().apply {
                clear()
                set(Calendar.YEAR, parts[0])
                set(Calendar.MONTH, parts[1] - 1)
                set(Calendar.DAY_OF_MONTH, parts[2])
                set(Calendar.HOUR_OF_DAY, 12)
                add(Calendar.DATE, days)
            }.let { calendar ->
                String.format(
                    Locale.ROOT, "%04d/%02d/%02d",
                    calendar.get(Calendar.YEAR),
                    calendar.get(Calendar.MONTH) + 1,
                    calendar.get(Calendar.DAY_OF_MONTH)
                )
            }
        }.getOrNull()
    }

    /** Current device date, represented in the Persian calendar (yyyy/MM/dd). */
    fun today(): String {
        val calendar = PersianCalendar().apply { timeInMillis = System.currentTimeMillis() }
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.ROOT, "%04d/%02d/%02d", year, month, day)
    }

    /** Persian-calendar month for a delivery timestamp, formatted yyyy/MM. */
    fun monthOf(epochMillis: Long): String {
        val calendar = PersianCalendar().apply { timeInMillis = epochMillis }
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        return String.format(Locale.ROOT, "%04d/%02d", year, month)
    }

    /** Persian-calendar day for an event timestamp, formatted yyyy/MM/dd. */
    fun dateOf(epochMillis: Long): String {
        val calendar = PersianCalendar().apply { timeInMillis = epochMillis }
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.ROOT, "%04d/%02d/%02d", year, month, day)
    }

    /** Uses the Jalali calendar break-year algorithm; true means Esfand has 30 days. */
    fun isLeapYear(jy: Int): Boolean {
        if (jy < breaks.first() || jy >= breaks.last()) return false
        var jp = breaks[0]
        var jump = 0
        var leapJ = -14
        for (i in 1 until breaks.size) {
            val jm = breaks[i]
            jump = jm - jp
            if (jy < jm) break
            leapJ += (jump / 33) * 8 + ((jump % 33) / 4)
            jp = jm
        }
        var n = jy - jp
        leapJ += (n / 33) * 8 + (((n % 33) + 3) / 4)
        if (jump % 33 == 4 && jump - n == 4) leapJ++
        val gy = jy + 621
        val leapG = gy / 4 - ((gy / 100 + 1) * 3) / 4 - 150
        val march = 20 + leapJ - leapG
        if (jump - n < 6) n = n - jump + ((jump + 4) / 33) * 33
        var leap = (((n + 1) % 33) - 1) % 4
        if (leap == -1) leap = 4
        @Suppress("UNUSED_VARIABLE") val unusedMarch = march
        return leap == 0
    }
}
