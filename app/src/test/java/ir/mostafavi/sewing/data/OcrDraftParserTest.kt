package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrDraftParserTest {
    @Test fun extractsPersianPhoneDateAndTomanAmountForCurrentJalaliYears() {
        val parsed = OcrDraftParser.parse("""مشتری: تست
شماره: ۰۹۱۲۳۴۵۶۷۸۹
موعد: ۱۴۰۵/۰۹/۲۰
اجرت: ۳,۵۰۰,۰۰۰ تومان""")
        assertEquals("09123456789", parsed.phone)
        assertEquals("1405/09/20", parsed.dueDateJalali)
        assertEquals("3500000", parsed.wageToman)
    }

    @Test fun extractsPhoneWhenOcrAddsSpacesOrHyphens() {
        assertEquals("09123456789", OcrDraftParser.parse("تماس: ۰۹۱۲-۳۴۵ ۶۷۸۹").phone)
    }

    @Test fun normalizesEquivalentIranianMobileFormats() {
        assertEquals("09123456789", OcrDraftParser.normalizePhone("۰۹۱۲۳۴۵۶۷۸۹"))
        assertEquals("09123456789", OcrDraftParser.normalizePhone("+98 912 345 6789"))
        assertEquals("09123456789", OcrDraftParser.normalizePhone("0098-912-345-6789"))
    }

    @Test fun ignoresInvalidDatesAndMissingAmount() {
        val parsed = OcrDraftParser.parse("شماره 09123456789 موعد 1405/12/30")
        assertEquals("", parsed.dueDateJalali)
        assertEquals("", parsed.wageToman)
    }
}
