package com.airwave.iptv.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.airwave.iptv.Asks
import com.airwave.iptv.LinkActivity
import com.airwave.iptv.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.DateFormat
import java.util.Date

/** "Tell me when this starts": one programme on one channel. */
data class Reminder(val channelId: String, val channel: String, val title: String, val start: Long, val stop: Long) {
    val key get() = "$start $channelId"
}

/**
 * Programme reminders. Android's alarm clock wakes the app a moment before the programme starts;
 * a notification then offers to switch over, and so does a strip across the app if it is open.
 * (Most TVs do not show notifications, so there the strip is what counts.)
 */
object Reminders {
    const val EARLY_MS = 60_000L
    private const val CHANNEL = "reminders"
    private const val ACTION = "com.airwave.iptv.REMIND"

    private lateinit var prefs: SharedPreferences
    internal var clock: () -> Long = System::currentTimeMillis
    private val _all = MutableStateFlow<List<Reminder>>(emptyList())
    /** Those still to come, soonest first. */
    val all: StateFlow<List<Reminder>> = _all
    private val _due = MutableStateFlow<Reminder?>(null)
    /** One whose moment has come while the app is open. */
    val due: StateFlow<Reminder?> = _due

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("reminders", Context.MODE_PRIVATE)
        _all.value = prefs.getString("all", "").orEmpty().split('\n').mapNotNull(::read).filter { it.stop > clock() }.sortedBy { it.start }
        arm(context)
    }

    private fun read(line: String): Reminder? {
        val f = line.split('\t')
        return if (f.size != 5) null else Reminder(f[2], f[3], f[4], f[0].toLongOrNull() ?: return null, f[1].toLongOrNull() ?: return null)
    }

    private fun save(list: List<Reminder>) {
        _all.value = list.sortedBy { it.start }
        prefs.edit().putString("all", _all.value.joinToString("\n") { "${it.start}\t${it.stop}\t${it.channelId}\t${it.channel}\t${it.title}" }).apply()
    }

    fun isSet(channelId: String, start: Long) = _all.value.any { it.channelId == channelId && it.start == start }

    /** Sets the reminder, or takes it back. Returns whether it is set afterwards. */
    fun toggle(context: Context, reminder: Reminder): Boolean {
        val had = _all.value.any { it.key == reminder.key }
        save(if (had) _all.value.filter { it.key != reminder.key } else _all.value + reminder.copy(channel = reminder.channel.replace('\t', ' '), title = reminder.title.replace('\t', ' ')))
        arm(context)
        return !had
    }

    /** One alarm, for the earliest reminder: when it goes off the next one is set. */
    fun arm(context: Context) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val next = _all.value.firstOrNull()
        val wanted = if (next != null) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val receiver = ComponentName(context, ReminderReceiver::class.java)
        if (context.packageManager.getComponentEnabledSetting(receiver) != wanted) context.packageManager.setComponentEnabledSetting(receiver, wanted, PackageManager.DONT_KILL_APP)
        if (next == null) { alarms.cancel(intent); return }
        val at = maxOf(next.start - EARLY_MS, clock() + 500)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        // Without leave to be exact, Android may be some minutes late.
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }

    /** The alarm went off: everything whose time has come is announced and leaves the list. */
    fun ring(context: Context) {
        val now = clock()
        val (ready, later) = _all.value.partition { it.start - EARLY_MS <= now + 1_000 }
        if (ready.isNotEmpty()) save(later)
        for (r in ready) if (r.stop > now) {
            _due.value = r
            announce(context, r)
        }
        arm(context)
    }

    fun answered() { _due.value = null }

    /** Opens the channel: from the strip as from the notification. */
    fun watch(context: Context, reminder: Reminder) {
        answered()
        context.startActivity(watchIntent(context, reminder).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun watchIntent(context: Context, r: Reminder) = Intent(Intent.ACTION_VIEW, Asks.watchUri(r.channelId), context, LinkActivity::class.java)

    private fun announce(context: Context, r: Reminder) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notes = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) notes.createNotificationChannel(NotificationChannel(CHANNEL, tr("Programme reminders"), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, r.key.hashCode(), watchIntent(context, r), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notes.notify(
            r.key.hashCode(),
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_airwave)
                .setContentTitle(r.title)
                .setContentText(tr("{0} on {1}", timeOf(r.start), r.channel))
                .setContentIntent(open)
                .addAction(0, tr("Watch"), open)
                .setAutoCancel(true)
                .setTimeoutAfter((r.stop - clock()).coerceAtLeast(60_000))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .build(),
        )
    }

    /** "Today, 8:30 PM" or "Fri, 8:30 PM". */
    fun dayAndTime(ms: Long): String {
        val day = java.text.SimpleDateFormat("EEE", Words.locale)
        val same = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT)
        return "${if (same.format(Date(ms)) == same.format(Date(clock()))) tr("Today") else day.format(Date(ms))}, ${timeOf(ms)}"
    }

    fun timeOf(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms)).replace('\u202f', ' ')
}

/** Called by Android: when a reminder is due, and after a restart or an update, when alarms have to be set again. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = Reminders.ring(context)
}
