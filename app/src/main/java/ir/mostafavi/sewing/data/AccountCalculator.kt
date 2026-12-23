package ir.mostafavi.sewing.data

/** Pure accounting calculations shared by the UI and unit tests. */
data class OrderAccountSummary(
    val orderId: Long,
    val wageToman: Long,
    val paidToman: Long,
    val balanceToman: Long
)

data class PaymentPreview(
    val balanceAfterPayment: Long,
    val isSettled: Boolean,
    val overpaymentToman: Long
)

data class WageEditPreview(
    val paidToman: Long,
    val balanceAfterEdit: Long,
    val overpaymentToman: Long
)

data class CustomerAccountSummary(
    val customerId: Long,
    val orderCount: Int,
    val wageToman: Long,
    val paidToman: Long,
    val balanceToman: Long
)

object AccountCalculator {
    private fun safeAdd(left: Long, right: Long): Long = when {
        right > 0L && left > Long.MAX_VALUE - right -> Long.MAX_VALUE
        right < 0L && left < Long.MIN_VALUE - right -> Long.MIN_VALUE
        else -> left + right
    }

    private fun safeSubtract(left: Long, right: Long): Long = when {
        right < 0L && left > Long.MAX_VALUE + right -> Long.MAX_VALUE
        right > 0L && left < Long.MIN_VALUE + right -> Long.MIN_VALUE
        else -> left - right
    }

    private fun safeSum(values: Sequence<Long>): Long =
        values.fold(0L, ::safeAdd)

    /** Preview only; a negative balance is retained as an explicit customer credit. */
    fun previewPayment(wageToman: Long, alreadyPaidToman: Long, newPaymentToman: Long): PaymentPreview? {
        if (wageToman < 0L || alreadyPaidToman < 0L || newPaymentToman <= 0L) return null
        val afterPayment = runCatching { Math.subtractExact(wageToman, Math.addExact(alreadyPaidToman, newPaymentToman)) }
            .getOrNull() ?: return null
        return PaymentPreview(
            balanceAfterPayment = afterPayment,
            isSettled = afterPayment == 0L,
            overpaymentToman = when {
                afterPayment == Long.MIN_VALUE -> Long.MAX_VALUE
                afterPayment < 0L -> -afterPayment
                else -> 0L
            }
        )
    }

    /** Preview changing an order's wage without modifying or discarding any recorded payments. */
    fun previewEditedOrderWage(
        orderId: Long,
        newWageToman: Long,
        payments: List<Payment>
    ): WageEditPreview? {
        if (orderId <= 0L || newWageToman < 0L) return null
        val paid = try {
            payments.asSequence().filter { it.orderId == orderId }.fold(0L) { total, payment ->
                if (payment.amountToman < 0L) throw ArithmeticException("Negative payment")
                Math.addExact(total, payment.amountToman)
            }
        } catch (_: ArithmeticException) {
            return null
        }
        val balance = try { Math.subtractExact(newWageToman, paid) }
        catch (_: ArithmeticException) { return null }
        return WageEditPreview(
            paidToman = paid,
            balanceAfterEdit = balance,
            overpaymentToman = if (balance == Long.MIN_VALUE) Long.MAX_VALUE else if (balance < 0L) -balance else 0L
        )
    }

    /** Preview an edited payment while excluding its current value from the already-paid total. */
    fun previewEditedPayment(
        wageToman: Long,
        payments: List<Payment>,
        targetPaymentId: Long,
        editedAmountToman: Long
    ): PaymentPreview? {
        if (wageToman < 0L || editedAmountToman <= 0L) return null
        val target = payments.firstOrNull { it.id == targetPaymentId } ?: return null
        val otherPayments = payments.asSequence()
            .filter { it.orderId == target.orderId && it.id != targetPaymentId }
        val paidWithoutTarget = try {
            otherPayments.fold(0L) { total, payment ->
                if (payment.amountToman < 0L) throw ArithmeticException("Negative payment")
                Math.addExact(total, payment.amountToman)
            }
        } catch (_: ArithmeticException) {
            return null
        }
        return previewPayment(wageToman, paidWithoutTarget, editedAmountToman)
    }

    fun forOrder(order: SewingOrder, payments: List<Payment>): OrderAccountSummary {
        val paid = safeSum(payments.asSequence()
            .filter { it.orderId == order.id }
            .map { it.amountToman })
        return OrderAccountSummary(
            orderId = order.id,
            wageToman = order.wageToman,
            paidToman = paid,
            balanceToman = safeSubtract(order.wageToman, paid)
        )
    }

    fun forCustomer(
        customer: Customer,
        orders: List<SewingOrder>,
        payments: List<Payment>
    ): CustomerAccountSummary {
        val customerOrders = orders.filter { it.customerId == customer.id }
        val orderIds = customerOrders.asSequence().map { it.id }.toSet()
        val wage = safeSum(customerOrders.asSequence().map { it.wageToman })
        val paid = safeSum(payments.asSequence()
            .filter { it.orderId in orderIds }
            .map { it.amountToman })
        return CustomerAccountSummary(
            customerId = customer.id,
            orderCount = customerOrders.size,
            wageToman = wage,
            paidToman = paid,
            balanceToman = safeSubtract(wage, paid)
        )
    }
}
