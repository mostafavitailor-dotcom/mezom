package ir.mostafavi.sewing.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountCalculatorTest {
    @Test fun customerTotalsCountOrderWageOnceEvenWithSeveralGarments() {
        val customer = Customer(id = 1, fullName = "مشتری")
        val order = SewingOrder(id = 10, customerId = 1, title = "مانتو", wageToman = 5_000_000)
        val payments = listOf(Payment(id = 1, orderId = 10, amountToman = 2_000_000, paymentDateJalali = "1405/01/01"))

        val result = AccountCalculator.forCustomer(customer, listOf(order), payments)

        assertEquals(1, result.orderCount)
        assertEquals(5_000_000L, result.wageToman)
        assertEquals(2_000_000L, result.paidToman)
        assertEquals(3_000_000L, result.balanceToman)
    }

    @Test fun customerTotalsExcludePaymentsForOtherCustomersAndOrphanOrders() {
        val customer = Customer(id = 1, fullName = "مشتری اول")
        val orders = listOf(
            SewingOrder(id = 10, customerId = 1, title = "سفارش اول", wageToman = 1_000),
            SewingOrder(id = 20, customerId = 2, title = "سفارش دوم", wageToman = 9_000)
        )
        val payments = listOf(
            Payment(id = 1, orderId = 10, amountToman = 250, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 20, amountToman = 8_000, paymentDateJalali = "1405/01/01"),
            Payment(id = 3, orderId = 999, amountToman = 7_000, paymentDateJalali = "1405/01/01")
        )

        val result = AccountCalculator.forCustomer(customer, orders, payments)

        assertEquals(1, result.orderCount)
        assertEquals(1_000L, result.wageToman)
        assertEquals(250L, result.paidToman)
        assertEquals(750L, result.balanceToman)
    }

    @Test fun overpaymentRemainsVisibleAsNegativeBalance() {
        val order = SewingOrder(id = 7, customerId = 1, title = "کت", wageToman = 100)
        val payments = listOf(Payment(id = 1, orderId = 7, amountToman = 130, paymentDateJalali = "1405/01/01"))

        val result = AccountCalculator.forOrder(order, payments)

        assertEquals(-30L, result.balanceToman)
    }

    @Test fun accountSummariesSaturateOverflowingTotalsWithoutWrapping() {
        val order = SewingOrder(id = 9, customerId = 1, title = "سفارش", wageToman = 100)
        val payments = listOf(
            Payment(id = 1, orderId = 9, amountToman = Long.MAX_VALUE, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 9, amountToman = 50, paymentDateJalali = "1405/01/02")
        )

        val orderSummary = AccountCalculator.forOrder(order, payments)
        assertEquals(Long.MAX_VALUE, orderSummary.paidToman)
        assertEquals(100L - Long.MAX_VALUE, orderSummary.balanceToman)

        val customer = Customer(id = 1, fullName = "مشتری")
        val customerSummary = AccountCalculator.forCustomer(customer, listOf(order), payments)
        assertEquals(Long.MAX_VALUE, customerSummary.paidToman)
        assertEquals(100L - Long.MAX_VALUE, customerSummary.balanceToman)
    }

    @Test fun editedPaymentPreviewRejectsNegativeExistingPayments() {
        val payments = listOf(
            Payment(id = 1, orderId = 7, amountToman = 300, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 7, amountToman = -200, paymentDateJalali = "1405/01/02")
        )
        assertEquals(null, AccountCalculator.previewEditedPayment(1_000, payments, 1, 400))
    }

    @Test fun paymentPreviewShowsRemainingBalanceAndSettlement() {
        val partial = AccountCalculator.previewPayment(1_000L, 300L, 200L)!!
        assertEquals(500L, partial.balanceAfterPayment)
        assertEquals(false, partial.isSettled)
        assertEquals(0L, partial.overpaymentToman)

        val settled = AccountCalculator.previewPayment(1_000L, 700L, 300L)!!
        assertEquals(0L, settled.balanceAfterPayment)
        assertEquals(true, settled.isSettled)
    }

    @Test fun paymentPreviewFlagsOverpaymentWithoutBlockingIt() {
        val preview = AccountCalculator.previewPayment(1_000L, 900L, 250L)!!
        assertEquals(-150L, preview.balanceAfterPayment)
        assertEquals(150L, preview.overpaymentToman)
    }

    @Test fun paymentPreviewRejectsInvalidOrOverflowingAmounts() {
        assertEquals(null, AccountCalculator.previewPayment(1_000L, 0L, 0L))
        assertEquals(null, AccountCalculator.previewPayment(-1L, 0L, 10L))
        assertEquals(null, AccountCalculator.previewPayment(Long.MAX_VALUE, Long.MAX_VALUE, 1L))
    }

    @Test fun editedPaymentPreviewExcludesTheOriginalPaymentAndIncludesOtherPayments() {
        val payments = listOf(
            Payment(id = 1, orderId = 7, amountToman = 300, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 7, amountToman = 200, paymentDateJalali = "1405/01/02"),
            Payment(id = 3, orderId = 8, amountToman = 900, paymentDateJalali = "1405/01/03")
        )
        val preview = AccountCalculator.previewEditedPayment(1_000, payments, 1, 400)!!
        assertEquals(400L, preview.balanceAfterPayment)
        assertEquals(0L, preview.overpaymentToman)
    }

    @Test fun editedPaymentPreviewRejectsMissingPaymentAndOverflowingOtherPayments() {
        assertEquals(null, AccountCalculator.previewEditedPayment(1_000, emptyList(), 10, 100))
        val payments = listOf(
            Payment(id = 1, orderId = 7, amountToman = 1, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 7, amountToman = Long.MAX_VALUE, paymentDateJalali = "1405/01/02")
        )
        assertEquals(null, AccountCalculator.previewEditedPayment(1_000, payments, 1, 100))
    }

    @Test fun editedOrderWagePreviewUsesOnlyThatOrdersPayments() {
        val payments = listOf(
            Payment(id = 1, orderId = 7, amountToman = 700, paymentDateJalali = "1405/01/01"),
            Payment(id = 2, orderId = 7, amountToman = 200, paymentDateJalali = "1405/01/02"),
            Payment(id = 3, orderId = 8, amountToman = 50_000, paymentDateJalali = "1405/01/03")
        )
        val preview = AccountCalculator.previewEditedOrderWage(7, 800, payments)!!
        assertEquals(900L, preview.paidToman)
        assertEquals(-100L, preview.balanceAfterEdit)
        assertEquals(100L, preview.overpaymentToman)
    }

    @Test fun editedOrderWagePreviewHandlesSettlementZeroWageAndOverflow() {
        val payment = Payment(id = 1, orderId = 7, amountToman = 500, paymentDateJalali = "1405/01/01")
        val settled = AccountCalculator.previewEditedOrderWage(7, 500, listOf(payment))!!
        assertEquals(0L, settled.balanceAfterEdit)
        assertEquals(0L, settled.overpaymentToman)
        val zeroWage = AccountCalculator.previewEditedOrderWage(7, 0, listOf(payment))!!
        assertEquals(-500L, zeroWage.balanceAfterEdit)
        assertEquals(500L, zeroWage.overpaymentToman)
        val overflow = listOf(
            Payment(id = 2, orderId = 7, amountToman = Long.MAX_VALUE, paymentDateJalali = "1405/01/01"),
            Payment(id = 3, orderId = 7, amountToman = 1, paymentDateJalali = "1405/01/02")
        )
        assertEquals(null, AccountCalculator.previewEditedOrderWage(7, 100, overflow))
        assertEquals(null, AccountCalculator.previewEditedOrderWage(0, 100, emptyList()))
    }

}
