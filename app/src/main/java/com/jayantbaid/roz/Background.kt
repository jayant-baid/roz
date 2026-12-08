package com.jayantbaid.roz

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import android.widget.RemoteViews
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One JSON file, written atomically so a crash or dead battery can't leave it half-saved. */
object Store {
    private fun file(c: Context) = File(c.filesDir, "state.json")

    @Synchronized fun read(c: Context): String =
        try {
            val b = AtomicFile(file(c)).readFully()
            val zipped = b.size > 1 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()
            if (zipped) String(java.util.zip.GZIPInputStream(b.inputStream()).use { it.readBytes() }) else String(b)
        } catch (e: java.io.FileNotFoundException) { "" }

    @Synchronized fun write(c: Context, json: String) {
        val f = AtomicFile(file(c))
        val out = f.startWrite()
        try { val zip = java.util.zip.GZIPOutputStream(out)
            zip.write(json.toByteArray())
            zip.finish()
            f.finishWrite(out) } catch (e: Exception) { f.failWrite(out); throw e }
    }

    @Synchronized fun keepBad(c: Context) {
        if (file(c).exists()) file(c).copyTo(File(c.filesDir, "state-unreadable-${System.currentTimeMillis()}.json"), true)
    }

    /** The day runs from 4 AM, matching engine.js. */
    fun today(): LocalDate = LocalDateTime.now().minusHours(4).toLocalDate()

    private fun done(day: JSONObject, item: JSONObject): Boolean {
        val r = day.optJSONObject("done")?.optJSONObject(item.getString("id")) ?: return false
        val target = if (item.optString("type") == "check") 1.0 else item.optDouble("target", 1.0)
        return r.optBoolean("tiny") || r.optDouble("n", 0.0) >= target
    }

    private fun items(day: JSONObject) = day.optJSONArray("items").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }

    /** Names still to do today; null when today's list hasn't been opened yet. */
    fun left(state: JSONObject): List<String>? {
        val day = state.optJSONObject("days")?.optJSONObject(today().toString()) ?: return null
        val pick = (day.optJSONArray("pick") ?: state.optJSONArray("big")?.takeIf { it.length() > 0 })?.let { p -> (0 until p.length()).map { p.getString(it) } }
        return items(day).filter { (pick == null || it.getString("id") in pick) && !done(day, it) }.map { it.getString("name") }
    }

    /** Roz can be set to begin on a later day; until then nothing is counted, reminded or blocked. */
    fun waiting(state: JSONObject) = state.optString("created") > today().toString()

    /** True when this task is finished today, or isn't on today's list at all. */
    fun unlocked(state: JSONObject, id: String): Boolean {
        val day = state.optJSONObject("days")?.optJSONObject(today().toString()) ?: return false
        val item = items(day).find { it.getString("id") == id } ?: return true
        return done(day, item)
    }

    /** Days since something was last done, or null if nothing ever was. */
    fun quietDays(state: JSONObject): Long? {
        val last = state.optString("last")
        if (last.isEmpty()) return null
        return ChronoUnit.DAYS.between(LocalDate.parse(last), today())
    }
}

object Reminders {
    private const val CHANNEL = "reminders"

    fun channel(c: Context) = c.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))

    fun open(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    fun alarm(c: Context, kind: String, name: String = "") = PendingIntent.getBroadcast(
        c, kind.hashCode(), Intent(c, AlarmReceiver::class.java).setAction(kind).putExtra("name", name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** OnePlus delays ordinary and even "exact" alarms by up to an hour. A clock alarm is the one kind it leaves alone. */
    fun setOnTime(c: Context, manager: AlarmManager, at: Long, alarm: PendingIntent) {
        if (android.os.Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, open(c)), alarm)
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
    }

    fun scheduleAll(c: Context) {
        Quiet.schedule(c)
        val settings = try { JSONObject(Store.read(c)).getJSONObject("settings") } catch (e: Exception) { return }
        val manager = c.getSystemService(AlarmManager::class.java)
        try {
            val state = JSONObject(Store.read(c))
            val at = LocalDate.parse(state.getString("created")).atTime(LocalTime.parse(settings.getJSONObject("morning").getString("time")))
            if (Store.waiting(state)) setOnTime(c, manager, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm(c, "start"))
            else if (at.toLocalDate() != LocalDate.now()) manager.cancel(alarm(c, "start"))
        } catch (e: Exception) { /* no valid start date */ }
        for (kind in listOf("morning", "evening")) {
            val s = settings.optJSONObject(kind)
            val time = try { LocalTime.parse(s?.optString("time")) } catch (e: Exception) { null }
            if (s == null || !s.optBoolean("on") || time == null) { manager.cancel(alarm(c, kind)); continue }
            var at = LocalDate.now().atTime(time)
            if (!at.isAfter(LocalDateTime.now().plusSeconds(5))) at = at.plusDays(1)
            setOnTime(c, manager, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm(c, kind))
        }
    }

    fun focus(c: Context, at: Long, name: String) {
        val manager = c.getSystemService(AlarmManager::class.java)
        if (at <= 0) manager.cancel(alarm(c, "focus"))
        else setOnTime(c, manager, at, alarm(c, "focus", name))
    }

    fun show(c: Context, kind: String, title: String, text: String) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        channel(c)
        manager.notify(kind.hashCode(), Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title).setContentText(text).setContentIntent(open(c)).setAutoCancel(true).build())
    }
}

/** Daily times when the chosen apps stay closed without a timer. */
object Quiet {
    private class Window(val from: LocalTime, val to: LocalTime, val unlock: String)

    private fun windows(state: JSONObject): List<Window?> {
        // A change to a running quiet time waits for the next day, and applies even if Roz isn't opened.
        val next = state.optJSONObject("quietNext")?.takeIf { it.optString("day") <= Store.today().toString() }?.optJSONArray("q")
        val a = next ?: state.optJSONArray("quiet") ?: return listOf(null, null)
        return (0 until a.length()).map { i ->
            val q = a.getJSONObject(i)
            if (!q.optBoolean("on")) null else try { Window(LocalTime.parse(q.getString("from")), LocalTime.parse(q.getString("to")), q.optString("unlock")) } catch (e: Exception) { null }
        }
    }

    /** When the quiet time running now ends, or null. A window may cross midnight. */
    private fun activeEnd(all: List<Window?>, now: LocalDateTime): LocalDateTime? =
        all.filterNotNull().flatMap { w -> listOf(now.toLocalDate().minusDays(1), now.toLocalDate()).map { d ->
            d.atTime(w.from) to (if (w.to > w.from) d.atTime(w.to) else d.plusDays(1).atTime(w.to))
        } }.filter { !now.isBefore(it.first) && now.isBefore(it.second) }.maxOfOrNull { it.second }

    /** Starts or stops quiet blocking to match the clock. A running focus timer is left alone. */
    fun apply(c: Context) {
        try {
            val state = JSONObject(Store.read(c))
            if (FocusGuard.timerRunning(c)) { FocusGuard.resume(c); return }
            val open = if (Store.waiting(state)) emptyList() else windows(state).filter { it != null && (it.unlock.isEmpty() || !Store.unlocked(state, it.unlock)) }
            val quiet = activeEnd(open, LocalDateTime.now())?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
            val end = maxOf(quiet, FocusGuard.hardUntil(c))
            val pkgs = state.optJSONArray("block")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            if (end > System.currentTimeMillis() && pkgs.isNotEmpty()) { if (!FocusGuard.alreadyQuiet(c, end, pkgs)) FocusGuard.start(c, end, "Quiet time", pkgs, true) }
            else if (FocusGuard.quietRunning(c)) FocusGuard.halt(c)
        } catch (e: Exception) { /* nothing saved yet, or Android refused a background start; tried again at the next alarm */ }
    }

    fun schedule(c: Context) {
        apply(c)
        val state: JSONObject
        val all: List<Window?>
        try { state = JSONObject(Store.read(c)); all = windows(state) } catch (e: Exception) { return }
        val first = if (Store.waiting(state)) try { LocalDate.parse(state.optString("created")) } catch (e: Exception) { null } else null
        val manager = c.getSystemService(AlarmManager::class.java)
        all.forEachIndexed { i, w ->
            val alarm = Reminders.alarm(c, "quiet$i")
            if (w == null) { manager.cancel(alarm); return@forEachIndexed }
            var at = LocalDate.now().atTime(w.from)
            if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
            if (first != null && at.toLocalDate() < first) at = first.atTime(w.from)
            // OnePlus stretches other exact alarms by up to an hour; alarm-clock alarms stay on time.
            Reminders.setOnTime(c, manager, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm)
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val kind = intent.action
        try {
            val state = JSONObject(Store.read(c))
            if (kind == "start") {
                Reminders.show(c, kind, "Today is day one", "Open Roz and begin with one small task.")
            } else if (kind == "focus") {
                Reminders.show(c, kind, "Timer finished", "${intent.getStringExtra("name")} is done. Open Roz to save it.")
            } else if (!Store.waiting(state) && (kind == "morning" || kind == "evening")) {
                val quiet = Store.quietDays(state)
                val left = Store.left(state)
                when {
                    quiet != null && quiet > 3 -> Reminders.show(c, kind, "Pick one small thing", "Your progress is still here. One task is enough today.")
                    kind == "morning" -> Reminders.show(c, kind, "Say your affirmations", "Then start with any one task.")
                    left == null -> Reminders.show(c, kind, "Today's list is ready", "Any one task counts.")
                    left.isNotEmpty() -> Reminders.show(c, kind, "${left.size} left today", left.take(4).joinToString(", "))
                }
            }
        } catch (e: Exception) {
            // Nothing saved yet, so there is nothing to remind about.
        }
        Reminders.scheduleAll(c)
        RozWidget.refresh(c)
    }
}

class RozWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = refresh(c)

    companion object {
        fun refresh(c: Context) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val name = ComponentName(c, RozWidget::class.java)
            if (manager.getAppWidgetIds(name).isEmpty()) return
            val left = try { Store.left(JSONObject(Store.read(c))) } catch (e: Exception) { null }
            val (title, text) = when {
                left == null -> "New day" to "Tap to open today's list"
                left.isEmpty() -> "All done" to "See you tomorrow"
                else -> "${left.size} left today" to left.joinToString("\n")
            }
            manager.updateAppWidget(name, RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(R.id.title, title)
                setTextViewText(R.id.text, text)
                setOnClickPendingIntent(R.id.root, Reminders.open(c))
            })
        }
    }
}
