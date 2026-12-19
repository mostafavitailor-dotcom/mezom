package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyInputTest {
    @Test fun parsesPersianAndArabicDigits() {
        assertEquals(1250000L, MoneyInput.parseNonNegative("۱۲۵۰۰۰۰"))
        assertEquals(1250000L, MoneyInput.parseNonNegative("١٢٥٠٠٠٠"))
    }

    @Test fun acceptsValidThousandsSeparators() {
        assertEquals(1250000L, MoneyInput.parseNonNegative("1,250,000"))
        assertEquals(1250000L, MoneyInput.parseNonNegative("۱٬۲۵۰٬۰۰۰"))
    }

    @Test fun acceptsSlashDotAndCommaGroupingSeparators() {
        assertEquals(1_000_000L, MoneyInput.parseNonNegative("1000/000"))
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("۱.۲۵۰.۰۰۰"))
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("1,250,000"))
    }

    @Test fun blankIsZeroAndOverflowIsRejected() {
        assertEquals(0L, MoneyInput.parseNonNegative("  "))
        assertNull(MoneyInput.parseNonNegative("999999999999999999999999"))
    }

    @Test fun acceptsFlexibleGroupingSeparators() {
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("12,50,000"))
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("۱.۲۵۰.۰۰۰"))
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("1٫250٫000"))
        assertNull(MoneyInput.parseNonNegative("-500"))
        assertNull(MoneyInput.parseNonNegative("1,,000"))
        assertNull(MoneyInput.parseNonNegative(".1000"))
        assertNull(MoneyInput.parseNonNegative("1000."))
    }

    @Test fun parsesPersianThousandsSeparatorAndFlexibleGrouping() {
        assertEquals(12_500_000L, MoneyInput.parseNonNegative("۱۲٬۵۰۰٬۰۰۰"))
        assertEquals(1_250_000L, MoneyInput.parseNonNegative("۱۲٬۵۰٬۰۰۰"))
    }

}
