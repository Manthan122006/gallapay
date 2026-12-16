package com.axiom.gaddi.device

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.work.*
import com.axiom.gaddi.MainActivity
import com.axiom.gaddi.R
import com.axiom.gaddi.data.*
import com.axiom.gaddi.rules.Money
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first

@EntryPoint @InstallIn(SingletonComponent::class) interface Parts { fun ops(): Ops; fun dao(): GaddiDao }

/** Once each morning: refresh the widget and tell the owner what is due. It reminds the owner only; nothing is ever sent to a buyer by itself. */
class Daily(private val c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val parts = EntryPointAccessors.fromApplication(c, Parts::class.java); HisaabWidget.paint(c, parts)
        if (inputData.getBoolean("quiet", false) || parts.dao().businessNow() == null) return Result.success()
        val dues = parts.ops().dues().first().filter { it.next != null }; val soon = today().toEpochDay() + 2; val bills = parts.dao().unpaidNow().filter { (it.dueDay ?: Long.MAX_VALUE) <= soon }
        if (dues.isNotEmpty()) tell(1, "dues", "Payments to collect", "${dues.size} ${if (dues.size == 1) "buyer is" else "buyers are"} ready for a reminder, ${Money.format(dues.sumOf { it.totalPaise })} in all")
        if (bills.isNotEmpty()) tell(2, "bills", "Bills to pay", "${bills.size} ${if (bills.size == 1) "bill is" else "bills are"} due within 2 days, ${Money.format(bills.sumOf { it.amountPaise })} in all")
        return Result.success()
    }
    private fun tell(id: Int, open: String, title: String, text: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = c.getSystemService(NotificationManager::class.java); m.createNotificationChannel(NotificationChannel("due", "Payments due", NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        m.notify(id, Notification.Builder(c, "due").setSmallIcon(R.drawable.ic_menu_book).setColor(0xFF1B2A4A.toInt()).setContentTitle(title).setContentText(text).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(c, "due").setSmallIcon(R.drawable.ic_menu_book).setContentTitle("Gaddi has something for you").build()).setContentIntent(open(c, open, id)).build())
    }
    companion object {
        fun open(c: Context, where: String?, id: Int): PendingIntent = PendingIntent.getActivity(c, id, Intent(c, MainActivity::class.java).putExtra("open", where).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun schedule(c: Context) { val now = LocalDateTime.now(); val nine = now.toLocalDate().atTime(9, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Daily>(Duration.ofDays(1)).setInitialDelay(Duration.between(now, nine)).build()) }
        fun refreshNow(c: Context) { if (AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, HisaabWidget::class.java)).isNotEmpty()) WorkManager.getInstance(c).enqueueUniqueWork("widget", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Daily>().setInputData(workDataOf("quiet" to true)).build()) }
    }
}

/** "Aaj ka hisaab" on the home screen. The owner places it, knowing it shows today's totals. */
class HisaabWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = Daily.refreshNow(c)
    companion object {
        suspend fun paint(c: Context, parts: Parts) {
            val m = AppWidgetManager.getInstance(c); val me = ComponentName(c, HisaabWidget::class.java); if (m.getAppWidgetIds(me).isEmpty()) return
            m.updateAppWidget(me, views(c, Ops.today(parts.dao().deals().first(), parts.dao().allLedger().first()), parts.dao().parties().first().sumOf { it.balancePaise.coerceAtLeast(0) }))
        }
        fun views(c: Context, t: Today, pending: Long) = RemoteViews(c.packageName, R.layout.hisaab_widget).apply {
            setTextViewText(R.id.sales, Money.format(t.salesPaise)); setTextViewText(R.id.bought, Money.format(t.purchasesPaise)); setTextViewText(R.id.money_in, Money.format(t.inPaise)); setTextViewText(R.id.money_out, Money.format(t.outPaise)); setTextViewText(R.id.pending, "To collect ${Money.format(pending)}")
            setTextViewText(R.id.title, if (Mode.isPractice(c)) "Aaj ka hisaab (practice)" else "Aaj ka hisaab"); setOnClickPendingIntent(R.id.widget, Daily.open(c, null, 9))
        }
    }
}
