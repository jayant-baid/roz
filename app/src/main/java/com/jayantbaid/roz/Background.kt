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

    /** True after a widget or timer changed the saved state, until the open screens have read it again. */
    @Volatile private var changed = false

    /** What the screens start from, and reload after a change they didn't make. */
    @Synchronized fun load(c: Context): String { changed = false; return read(c) }

    /** Saves from the screens. Refused when they are out of date, so they can't undo a tap on a widget. */
    @Synchronized fun save(c: Context, json: String): Boolean {
        if (changed) return false
        write(c, json)
        return true
    }

    /**
     * Brings the saved state up to now: saves a finished timer, starts today's list, then applies [change].
     * Returns the state, or null when Roz has never been opened or the file can't be read.
     */
    @Synchronized fun settle(c: Context, change: (JSONObject, String) -> Unit = { _, _ -> }): JSONObject? {
        val state: JSONObject
        try {
            state = JSONObject(read(c))
            val before = state.toString()
            val today = today().toString()
            // While Roz is on screen it ends its own timer, and offers to keep going.
            if (!MainActivity.visible) Rules.finish(state, today, System.currentTimeMillis())
            Rules.sync(state, today)
            change(state, today)
            val after = state.toString()
            if (after == before) return state
            write(c, after)
        } catch (e: Exception) { return null }
        changed = true
        MainActivity.reload()
        return state
    }

    @Synchronized fun keepBad(c: Context) {
        Backup.stop(c)
        if (file(c).exists()) file(c).copyTo(File(c.filesDir, "state-unreadable-${System.currentTimeMillis()}.json"), true)
    }

    /** The day runs from 4 AM, matching engine.js. */
    fun today(): LocalDate = LocalDateTime.now().minusHours(4).toLocalDate()

    /** Names still to do today; null when there is no list for today. */
    fun left(state: JSONObject): List<String>? = open(state)?.map { it.getString("name") }

    /** The tasks still to do today, main ones only unless a shorter list was picked. */
    fun open(state: JSONObject): List<JSONObject>? {
        val day = state.optJSONObject("days")?.optJSONObject(today().toString()) ?: return null
        val pick = (day.optJSONArray("pick") ?: state.optJSONArray("big")?.takeIf { it.length() > 0 })?.let { p -> (0 until p.length()).map { p.getString(it) } }
        return Rules.objects(day.optJSONArray("items")).filter { (pick == null || it.getString("id") in pick) && !Rules.done(day, it) }
    }

    /** Roz can be set to begin on a later day; until then nothing is counted, reminded or blocked. */
    fun waiting(state: JSONObject) = state.optString("created") > today().toString()

    /** Days since something was last done, or null if nothing ever was. */
    fun quietDays(state: JSONObject): Long? {
        val last = state.optString("last")
        if (last.isEmpty()) return null
        return ChronoUnit.DAYS.between(LocalDate.parse(last), today())
    }
}

object Reminders {
    private const val CHANNEL = "reminders"
    /** Starts the alarm name of a task's own reminder. */
    const val TASK = "task:"

    fun channel(c: Context) = c.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))

    /** Opens Roz, at a task or one of the places in MainActivity when [at] is given. */
    fun open(c: Context, at: String = ""): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java).setAction(at.ifEmpty { null }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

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
        val manager = c.getSystemService(AlarmManager::class.java)
        // A new day starts at 4 AM: widgets go back to undone.
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Store.today().plusDays(1).atTime(4, 0, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm(c, "newday"))
        try { // alarms are lost in a restart
            Rules.focus(JSONObject(Store.read(c)))?.let { if (it.isNull("paused") && it.getLong("end") > System.currentTimeMillis()) focus(c, it.getLong("end"), it.getString("name")) }
        } catch (e: Exception) { /* nothing saved yet */ }
        prefs(c).edit().putInt("boot", boots(c)).commit()
        try {
            val wanted = Rules.objects(JSONObject(Store.read(c)).optJSONArray("tasks")).filter { it.optString("at").isNotEmpty() && it.optString("end").isEmpty() }
            val ids = wanted.map { it.getString("id") }.toSet()
            // Remembered, because after a restored backup the old tasks are no longer in the list.
            for (id in prefs(c).getStringSet("set", emptySet())!! - ids) manager.cancel(alarm(c, TASK + id))
            prefs(c).edit().putStringSet("set", ids).commit()
            for (t in wanted) {
                val alarm = alarm(c, TASK + t.getString("id"))
                val time = try { LocalTime.parse(t.getString("at")) } catch (e: Exception) { continue }
                var at = LocalDate.now().atTime(time)
                if (!at.isAfter(LocalDateTime.now().plusSeconds(5))) at = at.plusDays(1)
                setOnTime(c, manager, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), alarm)
            }
        } catch (e: Exception) { /* nothing saved yet */ }
        val settings = try { JSONObject(Store.read(c)).getJSONObject("settings") } catch (e: Exception) { return }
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

    private fun prefs(c: Context) = c.getSharedPreferences("alarms", Context.MODE_PRIVATE)
    private fun boots(c: Context) = android.provider.Settings.Global.getInt(c.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)

    /**
     * A restart clears every alarm, and some phones, OnePlus among them, may not let an app start by itself to set
     * them again. So whatever runs Roz first after a restart, such as a widget being redrawn, sets them.
     */
    fun afterRestart(c: Context) {
        if (prefs(c).getInt("boot", -1) == boots(c)) return
        val known = prefs(c).contains("boot")
        scheduleAll(c)
        if (known) prefs(c).edit().putBoolean("missed", true).commit()
    }

    /** Android did start Roz after this restart. */
    fun started(c: Context) { prefs(c).edit().putBoolean("missed", false).commit() }
    fun missedRestart(c: Context) = prefs(c).getBoolean("missed", false)

    fun focus(c: Context, at: Long, name: String) {
        val manager = c.getSystemService(AlarmManager::class.java)
        if (at <= 0) manager.cancel(alarm(c, "focus"))
        else {
            c.getSystemService(NotificationManager::class.java).cancel("focus".hashCode()) // the last timer's, so this one makes a sound
            setOnTime(c, manager, at, alarm(c, "focus", name))
        }
    }

    /** One task's own reminder, with a button that starts or ticks it. Quiet when it is done or not for today. */
    fun task(c: Context, state: JSONObject, id: String) {
        val today = Store.today()
        val day = Rules.day(state, "$today") ?: return
        val it = Rules.item(state, "$today", id) ?: return
        val t = Rules.task(state, id) ?: return
        val focus = Rules.focus(state)
        if (t.optString("at").isEmpty() || t.optString("end").isNotEmpty() || Rules.done(day, it) || (Rules.running(state) && focus?.optString("id") == id)) return
        val timed = it.optString("type") == "time" && !Rules.low(day, it)
        val min = Rules.minutesLeft(state, day, it)
        val text = if (Rules.low(day, it)) it.getString("tiny") else listOf(t.optString("cue"), if (timed && t.optString("next").isNotEmpty()) "Start from: ${t.getString("next")}" else "").filter { it.isNotEmpty() }.joinToString(". ").ifEmpty { if (timed) "$min ${if (min == 1) "minute" else "minutes"}, apps closed" else "It is time" }
        val button = if (timed && Rules.running(state)) null else if (timed) "Start $min min" else if (it.optString("type") == "count" && !Rules.low(day, it)) "Add one" else "Mark done"
        val card = Card.show(c, if (button == null) Card.Note(id, it.getString("name"), text, Widgets.icon(c, it), id) else Card.Note(id, it.getString("name"), text, Widgets.icon(c, it), id, button) { Widgets.tap(c, id, false) })
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel("tasks", "Task reminders", NotificationManager.IMPORTANCE_HIGH))
        channel(c)
        // Under the card it only needs its sound, not a pop-up of its own.
        val note = Notification.Builder(c, if (card) CHANNEL else "tasks").setSmallIcon(R.drawable.ic_notify).setContentTitle(it.getString("name")).setContentText(text)
            .setContentIntent(open(c, id)).setAutoCancel(true)
            .setTimeoutAfter(today.plusDays(1).atTime(4, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis())
        if (button != null) note.addAction(Notification.Action.Builder(null, button, Widgets.tapIntent(c, id)).build())
        manager.notify(id, 0, note.build())
    }

    /** Takes away reminders for tasks that are done by now. */
    fun tidy(c: Context, state: JSONObject) {
        val today = Store.today().toString()
        val manager = c.getSystemService(NotificationManager::class.java)
        for (n in manager.activeNotifications) {
            val id = n.tag ?: continue
            if (over(state, today, id)) manager.cancel(id, 0)
        }
        for (id in Card.ids) {
            Rules.task(state, id) ?: continue // not about a task
            if (over(state, today, id)) Card.hide(c, id)
        }
    }

    /** Done, not for today, or its reminder was taken away. */
    private fun over(state: JSONObject, today: String, id: String): Boolean {
        val it = Rules.item(state, today, id) ?: return true
        return Rules.done(Rules.day(state, today)!!, it) || Rules.task(state, id)?.optString("at").isNullOrEmpty()
    }

    fun show(c: Context, kind: String, title: String, text: String) {
        Card.show(c, Card.Note(kind, title, text))
        val manager = c.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        channel(c)
        manager.notify(kind.hashCode(), Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title).setContentText(text).setContentIntent(open(c)).setAutoCancel(true).setOnlyAlertOnce(kind == "focus").build())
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
            val now = LocalDateTime.now()
            val opens = windows(state).filterNotNull().associateWith { if (it.unlock.isEmpty()) null else Rules.opensAt(state, Store.today().toString(), it.unlock) }
            val shut = if (Store.waiting(state)) emptyList() else opens.filter { (_, at) -> at == null || at > System.currentTimeMillis() }.keys.toList()
            val quiet = activeEnd(shut, now)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
            // Set only when nothing else would still keep the apps closed.
            val early = if (activeEnd(shut.filter { opens[it] == null }, now) != null) 0L else shut.filter { activeEnd(listOf(it), now) != null }.mapNotNull { opens[it] }.maxOrNull() ?: 0L
            val end = maxOf(quiet, FocusGuard.hardUntil(c))
            val pkgs = state.optJSONArray("block")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            if (end > System.currentTimeMillis() && pkgs.isNotEmpty()) { if (!FocusGuard.alreadyQuiet(c, end, pkgs)) FocusGuard.start(c, end, "Quiet time", pkgs, true); FocusGuard.openEarly(c, if (early < end) early else 0L) }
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
        if (kind == Intent.ACTION_BOOT_COMPLETED) Reminders.started(c)
        try {
            val state = Store.settle(c) ?: JSONObject(Store.read(c))
            if (kind?.startsWith(Reminders.TASK) == true) {
                Reminders.task(c, state, kind.removePrefix(Reminders.TASK))
            } else if (kind == "start") {
                Reminders.show(c, kind, "Today is day one", "Open Roz and begin with one small task.")
            } else if (kind == "focus") {
                Reminders.show(c, kind, "Timer finished", "${intent.getStringExtra("name")} is done. Your minutes are saved.")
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
        Widgets.refresh(c)
        if (kind == "newday" && Backup.due(c)) {
            val wait: PendingResult? = goAsync()
            Thread { try { Backup.run(c) } finally { wait?.finish() } }.start()
        }
    }
}

/** What is left today. A tap on a row ticks that task or starts its timer; the title opens Roz. */
class RozWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { Reminders.afterRestart(c); refresh(c, Store.settle(c)) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: android.os.Bundle) = Widgets.refresh(c)

    companion object {
        fun refresh(c: Context, state: JSONObject?) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(c, RozWidget::class.java))
            if (ids.isEmpty()) return
            val left = try { state?.let { Store.open(it) } } catch (e: Exception) { null }
            for (id in ids) manager.getAppWidgetOptions(id).let { manager.updateAppWidget(id, views(c, state, left, it.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT), it.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))) }
        }

        fun views(c: Context, state: JSONObject?, left: List<JSONObject>?, height: Int, width: Int = 0): RemoteViews {
            val (title, text) = when {
                left == null -> "Roz" to "Tap to open"
                state != null && Store.waiting(state) -> "Roz" to "Not started yet"
                left.isEmpty() -> "All done" to "See you tomorrow"
                else -> "${left.size} left today" to ""
            }
            // Rows are 44dp and the title about 58dp. A home screen that doesn't say how tall it is gets four rows.
            val fits = if (height <= 0) 4 else ((height - 58) / 44).coerceIn(1, 10)
            // The title says how many are left, so in a small widget another task is worth more than a line saying "and 2 more".
            val first = left.orEmpty().let { if (it.size > fits) it.take(if (fits > 2) fits - 1 else fits) else it }
            // The task whose timer is on always shows, in the last row if it would not fit.
            val timer = state?.let { Rules.focus(it) }?.optString("id")?.let { id -> left.orEmpty().find { it.getString("id") == id } }
            val rows = if (timer == null || timer in first) first else first.dropLast(1) + timer
            val more = left.orEmpty().size - rows.size
            return RemoteViews(c.packageName, R.layout.widget).apply {
                setTextViewText(R.id.title, title)
                // Its own id: rows have a "text" too, and a redraw in place would find theirs first.
                setTextViewText(R.id.more, if (more > 0 && fits > 2) "and $more more" else text)
                setViewVisibility(R.id.more, if (text.isEmpty() && (more == 0 || fits <= 2)) android.view.View.GONE else android.view.View.VISIBLE)
                removeAllViews(R.id.rows)
                for (t in rows) addView(R.id.rows, Widgets.row(c, state, t.getString("id"), width in 1..219))
                setOnClickPendingIntent(R.id.root, Reminders.open(c))
            }
        }
    }
}
