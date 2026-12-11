package ir.mostafavi.sewing.data

import org.junit.Assert.assertTrue
import org.junit.Test

class CsvReportTest {
    @Test fun includesUtf8BomAndQuotesPersianFields() {
        val csv = CsvReport.build(
            customers = listOf(Customer(id = 1, fullName = "مریم، رضایی", phone = "0912", notes = "یادداشت")),
            orders = emptyList(), garments = emptyList(), payments = emptyList()
        )
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"مریم، رضایی\""))
    }

    @Test fun exportsRepairOrdersAndTheirPayments() {
        val csv = CsvReport.build(
            customers = emptyList(), orders = emptyList(), garments = emptyList(), payments = emptyList(),
            repairs = listOf(RepairOrder(id = 7, customerId = 2, garmentName = "مانتو", repairDescription = "تعویض زیپ", dueDateJalali = "1405/09/20", priceToman = 500000)),
            repairPayments = listOf(RepairPayment(id = 9, repairOrderId = 7, amountToman = 200000, paymentDateJalali = "1405/09/10", note = "بیعانه"))
        )
        assertTrue(csv.contains("\"تعمیر\""))
        assertTrue(csv.contains("\"پرداخت تعمیر\""))
        assertTrue(csv.contains("\"تعویض زیپ\""))
        assertTrue(csv.contains("\"بیعانه\""))
    }

    @Test fun exportsDirectRepairExpenses() {
        val csv = CsvReport.build(
            customers = emptyList(), orders = emptyList(), garments = emptyList(), payments = emptyList(),
            repairExpenses = listOf(RepairExpense(id = 12, repairOrderId = 7, title = "خرید زیپ", amountToman = 45000, expenseDateJalali = "1405/09/11", note = "زیپ فلزی"))
        )
        assertTrue(csv.contains("\"هزینه تعمیر\""))
        assertTrue(csv.contains("\"خرید زیپ\""))
        assertTrue(csv.contains("\"زیپ فلزی\""))
    }

    @Test fun escapesQuotesAndNeutralizesSpreadsheetFormulaPrefixes() {
        val csv = CsvReport.build(
            customers = listOf(Customer(id = 1, fullName = "=1+1", phone = "0912", notes = "گفت \"سلام\"")),
            orders = emptyList(), garments = emptyList(), payments = emptyList()
        )
        assertTrue(csv.contains("\"'=1+1\""))
        assertTrue(csv.contains("\"گفت \"\"سلام\"\"\""))
    }
}
