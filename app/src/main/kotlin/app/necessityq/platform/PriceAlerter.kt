package app.necessityq.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.necessityq.R

/** Tells about a price drop of a product the household chose (ROADMAP 0.7); each drop is told once, and remembered on the device. */
object PriceAlerter {
    private const val CHANNEL = "price_drops"
    private const val PREFS = "price_alerts"
    private const val KEEP = 300

    /** True the first time [key] is seen on this device (and remembers it). */
    private fun firstTime(context: Context, key: String): Boolean = synchronized(this) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val told = prefs.getString("told", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        if (key in told) return false
        prefs.edit().putString("told", (told + key).takeLast(KEEP).joinToString("\n")).apply()
        true
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "ירידות מחיר", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "כשמחיר של מוצר שבחרתם ירד בסופר שבמעקב"
            },
        )
    }

    @SuppressLint("MissingPermission")
    fun alert(context: Context, key: String, title: String, text: String) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        // not allowed: not remembered either, so it is told once the permission is given
        if (!allowed || !firstTime(context, key)) return
        ensureChannel(context)
        val open = Intent(context, app.necessityq.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tap = PendingIntent.getActivity(context, key.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(key.hashCode(), notification) }
    }
}
