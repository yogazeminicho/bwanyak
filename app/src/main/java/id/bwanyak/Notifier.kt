package id.bwanyak

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifier {
    const val CH_MSG = "messages"
    const val CH_SERVICE = "service"
    const val EXTRA_ACCOUNT = "account"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_MSG, "Pesan masuk", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Sesi aktif", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Notifikasi tetap yang menjaga akun tetap tersambung"
                setShowBadge(false)
            }
        )
    }

    private fun notifId(accountId: String) = 1000 + (accountId.hashCode() and 0xffff)

    fun openIntent(ctx: Context, accountId: String?): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (accountId != null) i.putExtra(EXTRA_ACCOUNT, accountId)
        return PendingIntent.getActivity(
            ctx, accountId?.hashCode() ?: 0, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun showMessage(ctx: Context, acc: Account, title: String, body: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val n = NotificationCompat.Builder(ctx, CH_MSG)
            .setSmallIcon(R.drawable.ic_stat_chat)
            .setContentTitle(title.ifBlank { "WhatsApp" })
            .setContentText(body)
            .setSubText(acc.name)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup("acc_${acc.id}")
            .setContentIntent(openIntent(ctx, acc.id))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(notifId(acc.id), n)
        } catch (_: SecurityException) {}
    }

    fun cancel(ctx: Context, accountId: String) {
        NotificationManagerCompat.from(ctx).cancel(notifId(accountId))
    }
}
