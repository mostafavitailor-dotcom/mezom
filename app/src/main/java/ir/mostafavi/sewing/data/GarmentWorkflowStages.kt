package ir.mostafavi.sewing.data

/** Nine independent customer-facing milestones for each garment. */
object GarmentWorkflowStages {
    const val MEASUREMENT = "اندازه گیری"
    // Kept as an alias so older source references compile while the stored label is normalized.
    const val MEASUREMENT_AND_FABRIC = MEASUREMENT
    const val FABRIC_RECEIVED = "دریافت پارچه"
    const val PATTERN_MAKING = "الگو سازی"
    const val FABRIC_CUTTING = "برش پارچه"
    const val FIRST_FITTING = "پرو اول"
    const val SECOND_FITTING = "پرو دوم"
    const val THIRD_FITTING = "پرو سوم"
    const val READY_FOR_DELIVERY = "آماده تحویل"
    const val DELIVERED = "تحویل شد"

    val ordered: List<String> = listOf(
        MEASUREMENT,
        FABRIC_RECEIVED,
        PATTERN_MAKING,
        FABRIC_CUTTING,
        FIRST_FITTING,
        SECOND_FITTING,
        THIRD_FITTING,
        READY_FOR_DELIVERY,
        DELIVERED
    )

    fun isDelivered(stage: String): Boolean = stage == DELIVERED || stage == "تحویل‌شده" || stage == "تحویل لباس"

    fun indexOf(stage: String): Int = ordered.indexOf(stage).takeIf { it >= 0 } ?: when (stage) {
        "اندازه‌گیری و تحویل پارچه", "اندازه گیری و تحویل پارچه" -> ordered.indexOf(MEASUREMENT)
        "برش‌خورده" -> ordered.indexOf(FABRIC_CUTTING)
        "در حال دوخت" -> ordered.indexOf(PATTERN_MAKING)
        "آماده پرو" -> ordered.indexOf(FIRST_FITTING)
        "آماده اتو" -> ordered.indexOf(THIRD_FITTING)
        "آماده تحویل" -> ordered.indexOf(READY_FOR_DELIVERY)
        "تحویل‌شده", "تحویل لباس" -> ordered.indexOf(DELIVERED)
        else -> -1
    }
}
