package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JalaliDateTest {
    @Test fun normalizesPersianAndArabicDigits() {
        assertEquals("1405/09/16", JalaliDate.normalize("۱۴۰۵/۹/۱۶"))
        assertEquals("1405/09/16", JalaliDate.normalize("١٤٠٥-٩-١٦"))
    }

    @Test fun validatesEsfandAgainstLeapYear() {
        assertTrue(JalaliDate.isLeapYear(1399))
        assertTrue(JalaliDate.isLeapYear(1403))
        assertEquals("1399/12/30", JalaliDate.normalize("۱۳۹۹/۱۲/۳۰"))
        assertEquals("1403/12/30", JalaliDate.normalize("۱۴۰۳/۱۲/۳۰"))
        assertNull(JalaliDate.normalize("1400/12/30"))
        assertNull(JalaliDate.normalize("1404/12/30"))
    }

    @Test fun rejectsImpossibleDaysAndOutOfRangeYears() {
        assertNull(JalaliDate.normalize("1405/01/32"))
        assertNull(JalaliDate.normalize("1405/07/31"))
        assertNull(JalaliDate.normalize("1299/01/01"))
        assertNull(JalaliDate.normalize("1501/01/01"))
        assertNull(JalaliDate.normalize("1405/13/01"))
    }
}
