package ir.mostafavi.sewing

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.ibm.icu.util.PersianCalendar
import androidx.core.app.NotificationCompat
import ir.mostafavi.sewing.data.AppDatabase
import ir.mostafavi.sewing.data.Garment
import ir.mostafavi.sewing.data.GarmentWorkflowStages
import ir.mostafavi.sewing.data.JalaliDate
import ir.mostafavi.sewing.data.SewingOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Schedules delivery and three fitting reminders for active garments/orders. */
object DeliveryReminderScheduler {
    private const val CHANNEL_ID = "delivery_deadlines"
    private const val EXTRA_ORDER_ID = "order_id"
    private const val EXTRA_TITLE = "reminder_title"
    private const val EXTRA_TEXT = "reminder_text"
    private const val EXTRA_NOTIFICATION_ID = "notification_id"

    fun scheduleAll(context: Context, orders: List<SewingOrder>, garments: List<Garment>) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = context.getSharedPreferences("delivery_reminders", Context.MODE_PRIVATE)
        prefs.getStringSet("scheduled_order_ids", emptySet()).orEmpty().forEach { rawId ->
            rawId.toLongOrNull()?.let { oldId ->
                cancel(context, oldId, 0)
                cancel(context, oldId, 1)
            }
        }
        prefs.edit().putStringSet("scheduled_order_ids", orders.map { it.id.toString() }.toSet()).apply()
        orders.forEach { order ->
            val related = garments.filter { it.orderId == order.id }
            // Keep an order-level alarm only for legacy orders that have no garment rows.
            if (related.isEmpty()) {
                val date = JalaliDate.normalize(order.dueDateJalali) ?: return@forEach
                val delivery = jalaliDateAt(date, 9)
                val before = delivery - AlarmManager.INTERVAL_DAY
                val now = System.currentTimeMillis()
                if (before > now) schedule(context, manager, order, 0, before,
                    "یادآوری موعد فردا", "فردا موعد تحویل سفارش «${order.title}» است.")
                if (delivery > now) schedule(context, manager, order, 1, delivery,
                    "موعد تحویل امروز", "امروز موعد تحویل سفارش «${order.title}» است.")
            }
        }
        val oldGarments = prefs.getStringSet("scheduled_garment_ids", emptySet()).orEmpty()
        oldGarments.forEach { it.toLongOrNull()?.let { id -> (0..7).forEach { kind -> cancelGarment(context, id, kind) } } }
        prefs.edit().putStringSet("scheduled_garment_ids", garments.map { it.id.toString() }.toSet()).apply()
        garments.forEach { garment ->
            val stageIndex = GarmentWorkflowStages.indexOf(garment.stage)
            if (stageIndex < 0 || GarmentWorkflowStages.isDelivered(garment.stage)) return@forEach
            val order = orders.firstOrNull { it.id == garment.orderId } ?: return@forEach
            val deliveryDate = JalaliDate.normalize(garment.dueDateJalali)
                ?: JalaliDate.normalize(order.dueDateJalali)
            deliveryDate?.let { date ->
                val delivery = jalaliDateAt(date, 9)
                val before = delivery - AlarmManager.INTERVAL_DAY
                val now = System.currentTimeMillis()
                if (before > now) scheduleGarment(context, manager, garment, order, 6, before,
                    "یادآوری موعد فردا", "فردا موعد تحویل لباس «${garment.garmentName}» برای سفارش «${order.title}» است.")
                if (delivery > now) scheduleGarment(context, manager, garment, order, 7, delivery,
                    "موعد تحویل امروز", "امروز موعد تحویل لباس «${garment.garmentName}» برای سفارش «${order.title}» است.")
            }
            val deadlines = listOf(
                Triple(garment.firstFittingDateJalali, 0, "اول" to 4),
                Triple(garment.secondFittingDateJalali, 1, "دوم" to 5),
                Triple(garment.thirdFittingDateJalali, 2, "سوم" to 6)
            )
            deadlines.forEach deadlineLoop@ { (rawDate, kind, stageInfo) ->
                val (label, fittingStageIndex) = stageInfo
                if (rawDate.isBlank() || stageIndex > fittingStageIndex) return@deadlineLoop
                val normalized = JalaliDate.normalize(rawDate) ?: return@deadlineLoop
                val at = jalaliDateAt(normalized, 9)
                val before = at - AlarmManager.INTERVAL_DAY
                val now = System.currentTimeMillis()
                if (before > now) scheduleGarment(context, manager, garment, order, kind, before,
                    "یادآوری پرو $label", "فردا موعد پرو $label لباس «${garment.garmentName}» برای سفارش «${order.title}» است.")
                if (at > now) scheduleGarment(context, manager, garment, order, kind + 3, at,
                    "موعد پرو $label امروز", "امروز موعد پرو $label لباس «${garment.garmentName}» برای سفارش «${order.title}» است.")
            }
        }
    }

    private fun scheduleGarment(context: Context, manager: AlarmManager, garment: Garment, order: SewingOrder, kind: Int, at: Long, title: String, text: String) {
        val intent = Intent(context, DeliveryReminderReceiver::class.java).apply {
            data = Uri.parse("mezom://reminder/garment/${garment.id}/$kind")
            putExtra(EXTRA_ORDER_ID, order.id)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_TEXT, text)
            putExtra(EXTRA_NOTIFICATION_ID, garmentRequestCode(garment.id, kind))
        }
        val pending = PendingIntent.getBroadcast(context, garmentRequestCode(garment.id, kind), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    private fun cancelGarment(context: Context, garmentId: Long, kind: Int) {
        val intent = Intent(context, DeliveryReminderReceiver::class.java).apply {
            data = Uri.parse("mezom://reminder/garment/$garmentId/$kind")
        }
        val pending = PendingIntent.getBroadcast(context, garmentRequestCode(garmentId, kind), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
    }

    private fun garmentRequestCode(id: Long, kind: Int): Int = (id.hashCode() * 31 + kind + 1_500_000_000)

    private fun schedule(context: Context, manager: AlarmManager, order: SewingOrder, kind: Int, at: Long, title: String, text: String) {
        val intent = Intent(context, DeliveryReminderReceiver::class.java).apply {
            data = Uri.parse("mezom://reminder/order/${order.id}/$kind")
            putExtra(EXTRA_ORDER_ID, order.id)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_TEXT, text)
            putExtra(EXTRA_NOTIFICATION_ID, requestCode(order.id, kind))
        }
        val pending = PendingIntent.getBroadcast(context, requestCode(order.id, kind), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    private fun cancel(context: Context, orderId: Long, kind: Int) {
        val intent = Intent(context, DeliveryReminderReceiver::class.java).apply {
            data = Uri.parse("mezom://reminder/order/$orderId/$kind")
        }
        val pending = PendingIntent.getBroadcast(context, requestCode(orderId, kind), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
    }

    private fun requestCode(id: Long, kind: Int): Int = ((id % 1_000_000_000L) * 2 + kind).toInt()

    private fun jalaliDateAt(value: String, hour: Int): Long {
        val parts = value.split('/').map { it.toInt() }
        return PersianCalendar().apply {
            clear()
            set(PersianCalendar.YEAR, parts[0])
            set(PersianCalendar.MONTH, parts[1] - 1)
            set(PersianCalendar.DAY_OF_MONTH, parts[2])
            set(PersianCalendar.HOUR_OF_DAY, hour)
            set(PersianCalendar.MINUTE, 0)
            set(PersianCalendar.SECOND, 0)
            set(PersianCalendar.MILLISECOND, 0)
        }.timeInMillis
    }

    internal fun showNotification(context: Context, intent: Intent) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "یادآوری موعد تحویل", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(intent.getStringExtra(EXTRA_TITLE) ?: "یادآوری موعد تحویل")
            .setContentText(intent.getStringExtra(EXTRA_TEXT) ?: "یک سفارش موعد تحویل دارد.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(intent.getStringExtra(EXTRA_TEXT) ?: "یک سفارش موعد تحویل دارد."))
            .setContentIntent(open).setAutoCancel(true).build()
        try {
            val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, requestCode(intent.getLongExtra(EXTRA_ORDER_ID, 0), 0))
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) { }
    }
}

class DeliveryReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = AppDatabase.get(context)
                        val orders = db.orderDao().observeAll().first()
                        val garments = db.garmentDao().observeAll().first()
                        DeliveryReminderScheduler.scheduleAll(context, orders, garments)
                    } finally { pending.finish() }
                }
            }
            else -> DeliveryReminderScheduler.showNotification(context, intent)
        }
    }
}
