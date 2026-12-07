package app.necessityq.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.necessityq.R
import app.necessityq.domain.StoreFence
import app.necessityq.domain.StoreFences
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import java.time.LocalDate

/**
 * Knowing a supermarket was entered while the app is closed (ROADMAP 0.8, [StoreFences]): with the background-location
 * permission, the phone watches circles around the chosen supermarkets, and staying in one a few minutes brings a
 * notification once a day: "אתם ב… — פתחו את הרשימה עם המחירים שלו". Opening the app then loads the supermarket's
 * prices, as a visit does while it is open. The position never leaves the phone.
 * The circles are registered again whenever the app opens (Android drops them on a restart of the phone).
 */
object StoreVisits {
    private const val CHANNEL = "store_visits"
    private const val PREFS = "store_visits"
    const val EXTRA_BRANCH = "store_visit_branch"

    fun permitted(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val background = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine && background
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, StoreVisitReceiver::class.java)
        // geofencing writes the event into the intent, so it must be mutable
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    /** Watches [fences] (replacing what was watched); nothing without the permission. */
    @SuppressLint("MissingPermission")
    fun register(context: Context, fences: List<StoreFence>) {
        val app = context.applicationContext
        val client = LocationServices.getGeofencingClient(app)
        if (!permitted(app) || fences.isEmpty()) { clear(app); return }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("titles", fences.joinToString("\n") { "${it.branchId}\t${it.title.replace('\n', ' ').replace('\t', ' ')}" })
            .apply()
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_DWELL)
            .addGeofences(
                fences.map { f ->
                    Geofence.Builder()
                        .setRequestId(f.branchId)
                        .setCircularRegion(f.latitude, f.longitude, f.radiusMeters)
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setLoiteringDelay(StoreFences.DWELL_MILLIS)
                        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_DWELL)
                        .build()
                },
            )
            .build()
        val pending = pendingIntent(app)
        runCatching {
            client.removeGeofences(pending).addOnCompleteListener {
                runCatching { client.addGeofences(request, pending) }
            }
        }
    }

    /** Stops watching (the permission was taken away, or nothing to watch). */
    fun clear(context: Context) {
        runCatching { LocationServices.getGeofencingClient(context.applicationContext).removeGeofences(pendingIntent(context.applicationContext)) }
    }

    internal fun title(context: Context, branchId: String): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("titles", "").orEmpty()
            .lineSequence().map { it.split('\t', limit = 2) }.firstOrNull { it.size == 2 && it[0] == branchId }?.get(1)

    /** True the first time this supermarket is visited today (and remembers it). */
    internal fun firstToday(context: Context, branchId: String): Boolean = synchronized(this) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = StoreFences.visitKey(branchId, LocalDate.now().toEpochDay())
        val told = prefs.getString("told", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        if (key in told) return false
        prefs.edit().putString("told", (told + key).takeLast(50).joinToString("\n")).apply()
        true
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "כניסה לסופר", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "כשנכנסים לסופר: הרשימה עם המחירים שלו"
            },
        )
    }

    @SuppressLint("MissingPermission")
    internal fun notifyVisit(context: Context, branchId: String) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed || !firstToday(context, branchId)) return
        ensureChannel(context)
        val title = title(context, branchId) ?: "סופר"
        val open = Intent(context, app.necessityq.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_BRANCH, branchId)
        }
        val tap = PendingIntent.getActivity(context, branchId.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = "פתחו את הרשימה: המחירים של הסופר ייטענו והרשימה תושווה לפיהם."
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("אתם ב$title")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("visit:$branchId".hashCode(), notification) }
    }
}

/** Android tells that the phone has stayed in a watched supermarket ([StoreVisits]). */
class StoreVisitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            // the location was turned off: Android dropped the circles; the app registers them again when opened
            if (event.errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) StoreVisits.clear(context)
            return
        }
        if (event.geofenceTransition != Geofence.GEOFENCE_TRANSITION_DWELL) return
        event.triggeringGeofences.orEmpty().forEach { StoreVisits.notifyVisit(context, it.requestId) }
    }
}
