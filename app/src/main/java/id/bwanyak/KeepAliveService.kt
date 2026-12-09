package id.bwanyak

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Foreground service ringan: tidak memegang WebView sendiri, cuma mencegah Android
 * membunuh proses aplikasi saat di latar belakang, supaya akun yang "bangun"
 * tetap menerima pesan dan memunculkan notifikasi.
 */
class KeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            SessionManager.sleepAll()
            stopSelf()
            return START_NOT_STICKY
        }
        val awake = SessionManager.awakeCount()
        val total = Prefs.accounts().size
        val stopPi = android.app.PendingIntent.getService(
            this, 1, Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_chat)
            .setContentTitle("$awake dari $total akun WA aktif")
            .setContentText("Akun lain tidur untuk hemat RAM. Ketuk untuk membuka.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(Notifier.openIntent(this, null))
            .addAction(0, "Tidurkan semua", stopPi)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, 7, n, type)
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val ACTION_STOP = "stop"
        @Volatile private var running = false

        /** Dipanggil setiap jumlah sesi berubah. Hanya memulai service saat aplikasi di depan (aturan Android 12+). */
        fun refresh(ctx: Context) {
            val want = Prefs.keepAlive && SessionManager.awakeCount() > 0
            val i = Intent(ctx, KeepAliveService::class.java)
            if (want) {
                if (running || SessionManager.appInForeground) {
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(ctx, i)
                        running = true
                    } catch (_: Exception) {}
                }
            } else if (running) {
                ctx.stopService(i)
                running = false
            }
        }
    }
}
