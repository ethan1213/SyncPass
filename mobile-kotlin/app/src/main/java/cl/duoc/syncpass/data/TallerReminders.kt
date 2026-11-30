package cl.duoc.syncpass.data

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cl.duoc.syncpass.MainActivity
import java.time.*
import org.json.JSONArray
import org.json.JSONObject

/** Avisos locales: no necesitan red después de sincronizar una inscripción y su horario. */
object TallerReminders {
    private const val CHANNEL = "talleres"
    private fun prefs(context: Context) = context.getSharedPreferences("syncpass_reminders", Context.MODE_PRIVATE)
    fun preference(context: Context): String = prefs(context).getString("preference", "ambos") ?: "ambos"
    fun setPreference(context: Context, value: String) {
        require(value in setOf("30", "60", "ambos", "desactivado"))
        prefs(context).edit().putString("preference", value).apply()
    }
    internal fun startTime(value: String): Instant = runCatching { OffsetDateTime.parse(value).toInstant() }
        .getOrElse { LocalDateTime.parse(value).atZone(ZoneId.of("America/Santiago")).toInstant() }
    private fun pending(context: Context, data: JSONObject): PendingIntent {
        val key = data.getString("key")
        val intent = Intent(context, TallerReminderReceiver::class.java)
            .setData(Uri.parse("syncpass://reminder/$key"))
            .putExtra("key", key)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun clearAlarms(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val rows = JSONArray(prefs(context).getString("alarms", "[]"))
        for (i in 0 until rows.length()) alarm.cancel(pending(context, rows.getJSONObject(i)))
    }
    fun clear(context: Context) {
        clearAlarms(context)
        prefs(context).edit().remove("alarms").remove("owner").apply()
        NotificationManagerCompat.from(context).cancelAll()
    }
    fun sync(context: Context, owner: String, workshops: List<TallerDto>, enrollments: List<InscripcionDto>) {
        if (prefs(context).getString("owner", null) != owner) clear(context)
        clearAlarms(context)
        val rows = JSONArray()
        val minutes = when (preference(context)) { "30" -> listOf(30); "60" -> listOf(60); "ambos" -> listOf(60,30); else -> emptyList() }
        val active = enrollments.filter { it.estado == "pendiente" }.map { it.tallerId }.toSet()
        for (workshop in workshops.filter { it.id in active }) {
            val start = runCatching { startTime(workshop.fechaHora.orEmpty()) }.getOrNull() ?: continue
            for (minute in minutes) {
                val due = start.minusSeconds(minute * 60L).toEpochMilli()
                if (due <= System.currentTimeMillis()) continue
                val key = "$owner-${workshop.id}-$minute"
                val data = JSONObject().put("key",key).put("tallerId",workshop.id).put("due",due)
                    .put("title",workshop.title).put("text","Comienza en $minute minutos · ${workshop.fechaHora} · ${workshop.direccion.orEmpty()}")
                rows.put(data)
            }
        }
        prefs(context).edit().putString("owner",owner).putString("alarms",rows.toString()).apply()
        restore(context)
    }
    fun restore(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val rows = JSONArray(prefs(context).getString("alarms", "[]"))
        for (i in 0 until rows.length()) {
            val data = rows.getJSONObject(i)
            if (data.getLong("due") > System.currentTimeMillis())
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, data.getLong("due"), pending(context,data))
        }
    }
    fun deliver(context: Context, key: String) {
        val rows = JSONArray(prefs(context).getString("alarms", "[]"))
        for (i in 0 until rows.length()) {
            val data = rows.getJSONObject(i)
            if (data.getString("key") == key) show(context,key.hashCode(),data.getLong("tallerId"),data.getString("title"),data.getString("text"))
        }
    }
    fun confirmed(context: Context, tallerId: Long, title: String) = show(context,("confirmed-$tallerId").hashCode(),tallerId,"Inscripción confirmada",title)
    private fun show(context: Context, id: Int, tallerId: Long, title: String, text: String) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Tus talleres",NotificationManager.IMPORTANCE_DEFAULT))
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = Intent(context,MainActivity::class.java).setData(Uri.parse("syncpass://taller/$tallerId"))
            .putExtra("tallerId",tallerId).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val action = PendingIntent.getActivity(context,0,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setContentIntent(action).build()
        runCatching { NotificationManagerCompat.from(context).notify(id,notice) }
    }
}

class TallerReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { intent.getStringExtra("key")?.let { TallerReminders.deliver(context,it) } }
}
class TallerReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,Intent.ACTION_MY_PACKAGE_REPLACED)) TallerReminders.restore(context)
    }
}
