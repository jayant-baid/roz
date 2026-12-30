package com.jayantbaid.roz

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Application
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.util.AtomicFile
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowSettings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.time.LocalTime

/** Windows can't rename a file over another, which is how Android finishes a save. Only the tests run there. */
@Implements(AtomicFile::class)
class WindowsAtomicFile {
    @RealObject private lateinit var real: AtomicFile
    @Implementation fun finishWrite(out: FileOutputStream) {
        out.close()
        val new = File(real.baseFile.path + ".new")
        new.copyTo(real.baseFile, true)
        new.delete()
    }
}

/** Taps the real widgets with Roz closed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [WindowsAtomicFile::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest {
    private lateinit var app: Application
    private val widgets get() = shadowOf(AppWidgetManager.getInstance(app))
    private val today = Store.today().toString()

    private fun task(id: String, type: String, target: Int, color: Int, icon: String) = JSONObject().put("id", id).put("name", id).put("type", type)
        .put("target", target).put("color", color).put("icon", icon).put("start", "2026-01-01").put("tiny", "").put("unit", if (type == "count") "glasses" else "")

    /** Last opened four days ago: today's list doesn't exist yet. */
    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication(); Card.clear(app)
        save(JSONObject().put("v", 1).put("created", "2026-01-01").put("days", JSONObject().put(Store.today().minusDays(4).toString(), JSONObject().put("items", JSONArray()).put("done", JSONObject())))
            .put("tasks", JSONArray(listOf(task("Gym", "check", 1, 0, "barbell"), task("Water", "count", 3, 1, "drop"), task("DSA", "time", 30, 2, "code"), task("YouTube", "time", 60, 3, "youtube-logo").put("aim", 120))))
            .put("affirmations", JSONArray()).put("focus", JSONObject.NULL).put("block", JSONObject.NULL)
            .put("settings", JSONObject("""{"morning":{"on":false,"time":"07:30"},"evening":{"on":false,"time":"20:30"}}""")))
    }

    private fun save(s: JSONObject) = Store.write(app, s.toString())
    private fun state() = JSONObject(Store.read(app))
    private fun n(id: String) = Rules.count(Rules.day(state(), today)!!, Rules.item(state(), today, id)!!)
    private fun add(id: String): Int = widgets.createWidget(TaskWidget::class.java, R.layout.task_small).also { Widgets.assign(app, it, id); Widgets.refresh(app, Store.settle(app)) }
    private fun shown(w: Int, id: Int) = widgets.getViewFor(w).findViewById<TextView>(id)
    private fun tap(w: Int) { widgets.getViewFor(w).findViewById<View>(R.id.root).performClick(); shadowOf(Looper.getMainLooper()).idle() }

    @Test fun `a tap ticks a task on a day Roz was not opened, and a second undoes it`() {
        val w = add("Gym")
        assertEquals("To do", shown(w, R.id.text).text)
        tap(w)
        assertEquals(1, n("Gym")); assertEquals("Done", shown(w, R.id.text).text); assertEquals(today, state().getString("last"))
        tap(w)
        assertEquals(0, n("Gym")); assertEquals("", state().getString("last"))
        assertNull("Roz must stay closed", shadowOf(app).nextStartedActivity)
    }

    @Test fun `a counter adds one and stops at its goal`() {
        val w = add("Water")
        repeat(3) { tap(w) }
        assertEquals("3 of 3", shown(w, R.id.text).text)
        tap(w)
        assertEquals(3, n("Water")); assertEquals("Water", shadowOf(app).nextStartedActivity.action)
    }

    @Test fun `a timer starts from the widget and its minutes are saved without opening Roz`() {
        val dsa = add("DSA"); val yt = add("YouTube")
        tap(dsa)
        val f = Rules.focus(state())!!
        assertEquals(30, f.getInt("min")); assertEquals(View.VISIBLE, shown(dsa, R.id.clock).visibility)
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { it.triggerAtMs == f.getLong("end") })
        tap(yt) // one timer at a time: this shows the one that runs
        assertEquals(MainActivity.TIMER, shadowOf(app).nextStartedActivity.action); assertEquals("DSA", Rules.focus(state())!!.getString("id"))
        save(state().also { Rules.focus(it)!!.put("end", System.currentTimeMillis() - 5) })
        repeat(2) { AlarmReceiver().onReceive(app, Intent("focus").putExtra("name", "DSA")) }
        assertNull(Rules.focus(state())); assertEquals(30, n("DSA")); assertEquals("Done", shown(dsa, R.id.text).text)
        tap(yt)
        assertEquals("YouTube", Rules.focus(state())!!.getString("id"))
    }

    private fun allowBlocking() {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        ShadowSettings.setCanDrawOverlays(true)
        save(state().put("block", JSONArray(listOf("com.instagram.android")))); Widgets.refresh(app)
    }

    /** A morning quiet time that is running now and waits for [task]. */
    private fun quiet(task: String) {
        fun at(h: Long) = LocalTime.now().plusHours(h).withSecond(0).withNano(0).toString()
        save(state().put("quiet", JSONArray("""[{"on":true,"from":"${at(-1)}","to":"${at(1)}","unlock":"$task"},{"on":false,"from":"23:00","to":"04:00"}]""")))
        Quiet.apply(app); assertTrue(FocusGuard.quietRunning(app))
    }
    private fun ago(minutes: Int, id: String) = save(state().also { Rules.day(it, today)!!.getJSONObject("at").put(id, System.currentTimeMillis() - minutes * 60_000L) })
    private fun notes() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { "${it.extras.getString("android.title")}: ${it.extras.getString("android.text")}" }
    private fun runGuard() { Robolectric.buildService(FocusGuard::class.java).create(); shadowOf(Looper.getMainLooper()).idle() }

    @Test fun `a tick opens the apps only after ten minutes`() {
        val gym = add("Gym"); allowBlocking(); quiet("Gym")
        val end = FocusGuard.quietUntil(app)
        tap(gym)
        assertTrue(FocusGuard.quietRunning(app)); assertNotEquals(end, FocusGuard.quietUntil(app))
        tap(gym); assertEquals("undone, so the full time again", end, FocusGuard.quietUntil(app))
        tap(gym); ago(11, "Gym"); FocusGuard.openEarly(app, 1); runGuard() // the running blocker notices by itself
        assertFalse(FocusGuard.quietRunning(app))
    }

    @Test fun `a task with minutes opens the apps only through its timer`() {
        Store.settle(app); allowBlocking(); quiet("DSA")
        Widgets.tap(app, "DSA", true)
        assertEquals(30, n("DSA")); ago(60, "DSA"); Quiet.apply(app); assertTrue(FocusGuard.quietRunning(app))
        save(state().also { Rules.day(it, today)!!.put("focus", JSONObject().put("DSA", 30)) }); Quiet.apply(app)
        assertFalse(FocusGuard.quietRunning(app))
    }

    @Test fun `removing the task, or moving it to another day today, keeps quiet time`() {
        Store.settle(app); allowBlocking(); quiet("Gym")
        val other = JSONArray(listOf((Store.today().dayOfWeek.value + 1) % 7))
        save(state().also { Rules.task(it, "Gym")!!.put("days", other); it.put("hold", JSONObject().put("day", today).put("id", "Gym")) }); Store.settle(app); Quiet.apply(app)
        assertTrue(FocusGuard.quietRunning(app))
        save(state().also { it.remove("hold"); Rules.task(it, "Gym")!!.put("end", today) }); Store.settle(app); Quiet.apply(app)
        assertTrue(FocusGuard.quietRunning(app))
        save(state().also { Rules.task(it, "Gym")!!.remove("end") }); Quiet.apply(app) // simply not planned for today
        assertFalse(FocusGuard.quietRunning(app))
    }

    @Test fun `the end of a timer says whether the apps are open`() {
        Store.settle(app); allowBlocking()
        fun ended() { app.getSharedPreferences("guard", 0).edit().clear().putLong("end", 1).putString("name", "DSA").putStringSet("pkgs", setOf("com.instagram.android")).commit(); runGuard() }
        ended(); assertTrue(notes().toString(), "Timer finished: DSA is done. Your apps are open again." in notes())
        quiet(""); ended()
        assertTrue(notes().toString(), notes().any { it.startsWith("Timer finished: DSA is done. Quiet time goes on until") }); assertTrue(FocusGuard.quietRunning(app))
        // On screen, Roz ends the timer itself. This can't know yet whether that opens the apps, so it says nothing.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        val screen = Robolectric.buildActivity(MainActivity::class.java).create().start(); ended(); screen.stop()
        assertTrue(notes().toString(), notes().none { it.startsWith("Timer") })
    }

    @Test fun `making the task easier today does not open the apps sooner`() {
        Store.settle(app); allowBlocking(); quiet("DSA")
        save(state().also { Rules.task(it, "DSA")!!.put("target", 1); it.put("hold", JSONObject().put("day", today).put("id", "DSA")) }); Store.settle(app)
        save(state().also { Rules.day(it, today)!!.put("focus", JSONObject().put("DSA", 1)) }); Quiet.apply(app)
        assertTrue(FocusGuard.quietRunning(app))
        save(state().also { it.getJSONObject("hold").put("day", "2026-01-01") }); Quiet.apply(app)
        assertFalse(FocusGuard.quietRunning(app))
    }

    private val file = Uri.parse("content://drive/roz.json")
    private var saved = ByteArrayOutputStream()
    private fun place(works: Boolean) = shadowOf(app.contentResolver).run {
        registerOutputStreamSupplier(file) { if (works) ByteArrayOutputStream().also { saved = it } else throw java.io.IOException("offline") }
        registerInputStreamSupplier(file) { saved.toByteArray().inputStream() }
    }
    private fun backup() = JSONObject(Backup.status(app))
    private fun lastWas(days: Long) = app.getSharedPreferences("backup", 0).edit().putString("last", Store.today().minusDays(days).toString()).commit()

    @Test fun `a backup is written as often as chosen`() {
        Store.settle(app); assertFalse(Backup.due(app)); assertFalse(Backup.run(app))
        place(true); assertTrue(Backup.choose(app, file)); assertTrue(Backup.due(app))
        assertTrue(Backup.run(app)); assertEquals(Store.read(app), saved.toString()); assertEquals(today, backup().getString("last"))
        assertFalse(Backup.due(app)); lastWas(6); assertFalse(Backup.due(app)); lastWas(7); assertTrue(Backup.due(app))
        saved.reset(); AlarmReceiver().onReceive(app, Intent("newday"))
        for (i in 1..50) { if (!Backup.due(app)) break; Thread.sleep(100) }
        assertEquals(Store.read(app), saved.toString())
        for (every in listOf(30, 90)) { Backup.setEvery(app, every); lastWas(every - 1L); assertFalse(Backup.due(app)); lastWas(every.toLong()); assertTrue(Backup.due(app)) }
        Backup.setEvery(app, 0); Backup.choose(app, file); assertEquals(90, backup().getInt("every"))
        Backup.off(app); assertFalse(backup().getBoolean("on")); assertFalse(Backup.due(app))
    }

    @Test fun `a failed backup says so once and is tried again`() {
        Store.settle(app); place(false); Backup.choose(app, file)
        assertFalse(Backup.run(app)); assertTrue(backup().getBoolean("failed")); assertTrue(Backup.due(app)); assertEquals(1, notes().size)
        app.getSystemService(NotificationManager::class.java).cancelAll(); assertFalse(Backup.run(app)); assertEquals(0, notes().size)
        place(true); assertTrue(Backup.run(app)); assertFalse(backup().getBoolean("failed")); assertFalse(Backup.due(app))
    }

    @Test fun `a broken or empty state never replaces a good backup`() {
        Store.settle(app); place(true); Backup.choose(app, file); Backup.run(app); val good = saved.toString()
        File(app.filesDir, "state.json").writeText("{broken"); assertFalse(Backup.run(app)); assertEquals(good, saved.toString())
        Store.keepBad(app); save(JSONObject().put("tasks", JSONArray())) // what the screens do next: start again from nothing
        assertFalse(Backup.due(app)); assertFalse(Backup.run(app)); assertEquals(good, saved.toString()); assertTrue(backup().getBoolean("failed"))
    }

    private fun pause(left: Int, day: String = today) = save(state().also { Rules.focus(it)!!.put("paused", left * 60_000).put("key", day) })

    @Test fun `a paused timer continues from its widget, or gives way to another`() {
        val dsa = add("DSA"); val yt = add("YouTube")
        tap(dsa); pause(20); Widgets.refresh(app)
        assertEquals("Paused", shown(dsa, R.id.text).text)
        tap(dsa)
        val left = Rules.focus(state())!!.getLong("end") - System.currentTimeMillis()
        assertTrue(Rules.running(state())); assertTrue(left in 19 * 60_000L..20 * 60_000L); assertNull(shadowOf(app).nextStartedActivity)
        pause(20); Widgets.refresh(app); tap(yt)
        assertEquals("YouTube", Rules.focus(state())!!.getString("id")); assertEquals(10, n("DSA"))
    }

    @Test fun `a forgotten paused timer keeps its minutes when the day ends`() {
        Store.settle(app); val y = Store.today().minusDays(1).toString()
        save(state().also { Rules.start(it, today, "DSA", 1) }); pause(10, y)
        AlarmReceiver().onReceive(app, Intent("newday"))
        assertNull(Rules.focus(state())); assertEquals(20, Rules.day(state(), y)!!.getJSONObject("focus").getInt("DSA"))
    }

    @Test fun `a task reminds at its time, and its button starts it`() {
        Store.settle(app)
        save(state().also { Rules.task(it, "DSA")!!.put("at", "19:00").put("next", "Problem 3").put("cue", "After tea"); Rules.task(it, "Gym")!!.put("at", "07:00") })
        Reminders.scheduleAll(app)
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        fun set(id: String) = alarms.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == "task:$id" }
        assertEquals(1, set("DSA").size); assertEquals(1, set("Gym").size); assertEquals(0, set("Water").size)
        assertEquals(LocalTime.of(19, 0), java.time.Instant.ofEpochMilli(set("DSA")[0].triggerAtMs).atZone(java.time.ZoneId.systemDefault()).toLocalTime())
        fun fire(id: String) = AlarmReceiver().onReceive(app, Intent("task:$id"))
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        fire("Water"); fire("gone"); assertEquals(0, shown.size())
        fire("Gym"); assertEquals("Mark done", shown.getNotification("Gym", 0).actions[0].title)
        shown.getNotification("Gym", 0).actions[0].actionIntent.send(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, n("Gym")); assertNull(shown.getNotification("Gym", 0))
        fire("Gym"); assertNull("done already", shown.getNotification("Gym", 0))
        fire("DSA"); assertEquals(listOf("DSA: After tea. Start from: Problem 3"), notes().filter { it.startsWith("DSA") })
        assertEquals("Start 30 min", shown.getNotification("DSA", 0).actions[0].title)
        shown.getNotification("DSA", 0).actions[0].actionIntent.send(); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(Rules.running(state())); assertNull(shown.getNotification("DSA", 0))
        save(state().also { Rules.task(it, "DSA")!!.remove("at") }); Reminders.scheduleAll(app); assertEquals(0, set("DSA").size)
    }

    private fun card(id: Int) = Card.view!!.findViewById<TextView>(id)
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
    private fun press(id: Int) { pass(700); card(id).performClick(); shadowOf(Looper.getMainLooper()).idle() }

    /** Found by the owner: a second tap landed on the next card and started its timer. */
    @Test fun `a double tap does not reach the next card`() {
        Store.settle(app); allowBlocking(); save(state().also { s -> listOf("Gym", "DSA").forEach { Rules.task(s, it)!!.put("at", "07:00") } })
        for (id in listOf("Gym", "DSA")) AlarmReceiver().onReceive(app, Intent("task:$id"))
        card(R.id.tick).performClick(); assertEquals("just appeared", 0, n("Gym"))
        press(R.id.tick); assertEquals(1, n("Gym")); assertNull("a moment with no card", Card.view); assertEquals(listOf("DSA"), Card.ids)
        pass(620); assertEquals("DSA", card(R.id.title).text); card(R.id.tick).performClick(); assertFalse(Rules.running(state()))
        Card.view!!.performClick(); assertNull(shadowOf(app).nextStartedActivity)
        press(R.id.tick); assertTrue(Rules.running(state()))
    }

    /** The owner's phone has pop-up notifications switched off for every app. */
    @Test fun `a reminder is a card on the screen that starts or ticks its task`() {
        Store.settle(app); allowBlocking()
        save(state().also { s -> listOf("Gym", "Water", "DSA", "YouTube").forEach { Rules.task(s, it)!!.put("at", "07:00") } })
        fun fire(id: String) = AlarmReceiver().onReceive(app, Intent("task:$id"))
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        fire("Gym"); fire("DSA"); fire("Water") // together: one after another
        assertEquals(listOf("Gym", "DSA", "Water"), Card.ids); assertEquals("Gym", card(R.id.title).text); assertEquals("Mark done", card(R.id.tick).text)
        assertEquals("no pop-up under the card", "reminders", shown.getNotification("Gym", 0).channelId)
        press(R.id.tick); assertEquals(1, n("Gym")); assertNull(shown.getNotification("Gym", 0))
        pass(700); assertEquals("DSA", card(R.id.title).text); assertEquals("Start 30 min", card(R.id.tick).text)
        press(R.id.tick); assertTrue(FocusGuard.timerRunning(app)); assertNull(shadowOf(app).nextStartedActivity)
        pass(700); assertEquals("Water", card(R.id.title).text); press(R.id.more)
        assertNull(Card.view); assertEquals(0, n("Water")); assertNotNull("still in the notifications", shown.getNotification("Water", 0))
        fire("YouTube"); assertEquals("a timer runs, so it can only open Roz", "Open Roz", card(R.id.tick).text); press(R.id.tick); assertEquals("YouTube", shadowOf(app).nextStartedActivity.action)
    }

    @Test fun `a card goes when its task is done elsewhere, by itself, and when Roz opens`() {
        Store.settle(app); ShadowSettings.setCanDrawOverlays(true); save(state().also { Rules.task(it, "Gym")!!.put("at", "07:00") })
        fun fire() = AlarmReceiver().onReceive(app, Intent("task:Gym"))
        fire(); assertNotNull(Card.view); val s = state(); Rules.tap(s, today, "Gym", 1); save(s); Widgets.refresh(app); assertNull("a tap now would untick it", Card.view)
        Rules.tap(s, today, "Gym", 2); save(s)
        fire(); assertNotNull(Card.view); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(31)); assertNull(Card.view)
        fire(); assertNotNull(Card.view); Card.clear(app); assertNull(Card.view)
        Reminders.show(app, "focus", "Timer finished", "one"); val first = Card.view; Reminders.show(app, "focus", "Timer finished", "two"); assertSame(first, Card.view)
    }

    @Test fun `taking a reminder away clears what it left on the screen`() {
        Store.settle(app); ShadowSettings.setCanDrawOverlays(true); save(state().also { Rules.task(it, "Gym")!!.put("at", "07:00") })
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        AlarmReceiver().onReceive(app, Intent("task:Gym")); Widgets.refresh(app); assertNotNull(Card.view); assertNotNull(shown.getNotification("Gym", 0))
        save(state().also { Rules.task(it, "Gym")!!.remove("at") }); Widgets.refresh(app); assertNull(Card.view); assertNull(shown.getNotification("Gym", 0))
    }

    @Test fun `no card on a locked or dark screen, in a call, or without permission`() {
        Store.settle(app); save(state().also { Rules.task(it, "Gym")!!.put("at", "07:00") })
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        fun none(why: String) { shown.setNotificationsEnabled(true); AlarmReceiver().onReceive(app, Intent("task:Gym")); assertNull(why, Card.view); assertEquals(why, "tasks", shown.getNotification("Gym", 0).channelId) }
        ShadowSettings.setCanDrawOverlays(false); none("permission"); ShadowSettings.setCanDrawOverlays(true)
        val lock = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)); lock.setKeyguardLocked(true); none("locked"); lock.setKeyguardLocked(false)
        val power = shadowOf(app.getSystemService(android.os.PowerManager::class.java)); power.turnScreenOn(false); none("dark"); power.turnScreenOn(true)
        val audio = app.getSystemService(android.media.AudioManager::class.java); audio.mode = android.media.AudioManager.MODE_IN_CALL; none("call"); audio.mode = android.media.AudioManager.MODE_NORMAL
        val manager = app.getSystemService(NotificationManager::class.java); manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); none("do not disturb"); manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        AlarmReceiver().onReceive(app, Intent("task:Gym")); assertNotNull(Card.view)
    }

    private fun alarmsFor(id: String) = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.count { shadowOf(it.operation).savedIntent.action == "task:$id" }

    @Test fun `a restored backup leaves no alarm of a task it does not have`() {
        Store.settle(app); val before = Store.read(app)
        save(state().also { Rules.task(it, "Gym")!!.put("at", "07:00") }); Reminders.scheduleAll(app); assertEquals(1, alarmsFor("Gym"))
        save(JSONObject(before).also { s -> s.put("tasks", JSONArray(Rules.objects(s.getJSONArray("tasks")).filter { it.getString("id") != "Gym" })) }); Reminders.scheduleAll(app)
        assertEquals(0, alarmsFor("Gym"))
    }

    @Test fun `alarms come back after a restart even if the phone does not start Roz`() {
        fun boot(n: Int) = Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, n)
        val alarms = app.getSystemService(AlarmManager::class.java)
        boot(1); Store.settle(app); save(state().also { Rules.task(it, "Gym")!!.put("at", "07:00") }); Reminders.scheduleAll(app)
        alarms.cancel(Reminders.alarm(app, "task:Gym")); Reminders.afterRestart(app); assertEquals("same start, nothing to do", 0, alarmsFor("Gym"))
        boot(2); add("Gym"); TaskWidget().onUpdate(app, AppWidgetManager.getInstance(app), IntArray(0))
        assertEquals(1, alarmsFor("Gym")); assertTrue(Reminders.missedRestart(app))
        boot(3); AlarmReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); Reminders.afterRestart(app)
        assertFalse(Reminders.missedRestart(app))
    }

    @Test fun `rows of the list widget tick and start tasks`() {
        val w = widgets.createWidget(RozWidget::class.java, R.layout.widget); Widgets.refresh(app, Store.settle(app))
        fun rows() = widgets.getViewFor(w).findViewById<LinearLayout>(R.id.rows).let { r -> (0 until r.childCount).map { r.getChildAt(it) } }
        fun names() = rows().map { it.findViewById<TextView>(R.id.title).text.toString() }
        assertEquals(listOf("Gym", "DSA", "YouTube"), names()); assertEquals("3 left today", shown(w, R.id.title).text)
        rows()[0].performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, n("Gym")); assertEquals(listOf("DSA", "YouTube"), names()); assertNull(shadowOf(app).nextStartedActivity)
        rows()[0].performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(Rules.running(state())); assertEquals(View.VISIBLE, rows()[0].findViewById<View>(R.id.clock).visibility)
        val s = state(); val small = RozWidget.views(app, s, Store.open(s), 110).apply(app, FrameLayout(app))
        assertEquals(1, small.findViewById<LinearLayout>(R.id.rows).childCount)
        assertEquals("DSA", small.findViewById<LinearLayout>(R.id.rows).getChildAt(0).findViewById<TextView>(R.id.title).text); assertEquals(View.GONE, small.findViewById<View>(R.id.more).visibility)
        Rules.tap(s, today, "DSA", 1); Rules.tap(s, today, "YouTube", 1); RozWidget.views(app, s, Store.open(s), 110).reapply(app, small) // redrawn in place, as home screens do
        assertEquals("All done", small.findViewById<TextView>(R.id.title).text); assertEquals("See you tomorrow", small.findViewById<TextView>(R.id.more).text)
    }

    /** Found on the phone: beside "Tap when done" there was no room left for "Gym". */
    @Test @Config(qualifiers = "xxhdpi") fun `every size of the list widget shows whole names`() {
        save(state().apply { getJSONArray("tasks").getJSONObject(2).put("name", "Meditation") }) // the longest name in use
        val s = Store.settle(app)!!; val d = app.resources.displayMetrics.density
        for (running in listOf(false, true)) {
            if (running) Rules.start(s, today, "DSA", System.currentTimeMillis())
            for ((w, h) in listOf(141 to 150, 141 to 300, 160 to 150, 219 to 300, 220 to 300, 320 to 300)) {
                val list = RozWidget.views(app, s, Store.open(s), h, w).apply(app, FrameLayout(app))
                picture(list, "narrow-$w-$h-$running", (w * d).toInt(), (h * d).toInt())
                val rows = list.findViewById<LinearLayout>(R.id.rows)
                if (running) assertTrue(Rules.running(s)); assertEquals("Meditation", rows.getChildAt(1).findViewById<TextView>(R.id.title).text.toString())
                assertEquals(if (running) View.VISIBLE else View.GONE, rows.getChildAt(1).findViewById<View>(R.id.clock).visibility)
                assertTrue("two tasks at least", rows.childCount >= 2); assertTrue("cut off at $w x $h", rows.bottom <= list.height)
                for (i in 0 until rows.childCount) rows.getChildAt(i).findViewById<TextView>(R.id.title).let { assertEquals("${it.text} at $w", 0, it.layout.getEllipsisCount(0)) }
            }
        }
    }

    @Test fun `the running timer is always in the list widget`() {
        val s = Store.settle(app)!!; fun names(h: Int) = RozWidget.views(app, s, Store.open(s), h, 141).apply(app, FrameLayout(app)).findViewById<LinearLayout>(R.id.rows).let { r -> (0 until r.childCount).map { r.getChildAt(it).findViewById<TextView>(R.id.title).text.toString() } }
        assertEquals(listOf("Gym", "DSA"), names(150))
        Rules.start(s, today, "YouTube", System.currentTimeMillis())
        assertEquals(listOf("Gym", "YouTube"), names(150)); assertEquals(listOf("YouTube"), names(110)); assertEquals(listOf("Gym", "DSA", "YouTube"), names(300))
    }

    @Test fun `a timer and a hard moment close the chosen apps`() {
        val hard = add(Widgets.HARD); val dsa = add("DSA")
        assertEquals("Choose apps first", shown(hard, R.id.text).text)
        allowBlocking()
        tap(dsa)
        assertTrue(FocusGuard.timerRunning(app)); assertEquals(FocusGuard::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(setOf("com.instagram.android"), app.getSharedPreferences("guard", 0).getStringSet("pkgs", null))
        save(state().put("focus", JSONObject.NULL)); FocusGuard.halt(app)
        tap(hard)
        assertTrue(FocusGuard.quietRunning(app)); assertEquals(View.VISIBLE, shown(hard, R.id.clock).visibility); assertNull(shadowOf(app).nextStartedActivity)
        app.getSharedPreferences("limits", 0).edit().putLong("hard", 1).commit(); FocusGuard.halt(app)
        AlarmReceiver().onReceive(app, Intent("hardend"))
        assertEquals("Close apps", shown(hard, R.id.text).text)
    }

    @Test fun `out of date screens cannot undo a tap`() {
        val w = add("Gym")
        val old = Store.load(app)
        tap(w)
        assertFalse(Store.save(app, old)); assertEquals(1, n("Gym"))
        assertTrue(Store.save(app, Store.load(app)))
    }

    @Test fun `looking changes nothing, and nothing is made up before Roz is opened`() {
        Store.settle(app); Store.load(app)
        val before = Store.read(app)
        Store.settle(app); Widgets.refresh(app)
        assertEquals(before, Store.read(app)); assertTrue(Store.save(app, before))
        File(app.filesDir, "state.json").delete()
        val w = add("Gym")
        assertEquals("Tap to open", shown(w, R.id.text).text); assertEquals("", Store.read(app))
    }

    @Test fun `removed, resting and unset tasks say so`() {
        save(state().also { s -> Rules.task(s, "Gym")!!.put("end", today); Rules.task(s, "DSA")!!.put("days", JSONArray(listOf((Store.today().dayOfWeek.value + 1) % 7))) })
        assertEquals("Task removed", shown(add("Gym"), R.id.title).text); assertEquals("Not today", shown(add("DSA"), R.id.text).text)
        val w = widgets.createWidget(TaskWidget::class.java, R.layout.task_small); Widgets.refresh(app)
        assertEquals("Choose a task", shown(w, R.id.title).text)
        tap(w)
        assertEquals(WidgetSetup::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test fun `pinning from Roz sets the task, only for a Roz widget`() {
        val w = widgets.createWidget(TaskWidget::class.java, R.layout.task_small)
        for (id in listOf(w, 999)) TaskWidget().onReceive(app, Intent(TaskWidget.PINNED).putExtra("task", "Water").putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        assertEquals("Water", shown(w, R.id.title).text); assertFalse(app.getSharedPreferences("widgets", 0).contains("999"))
    }

    @Test fun `the picker sets the chosen task`() {
        val w = widgets.createWidget(TaskWidget::class.java, R.layout.task_small)
        val a = Robolectric.buildActivity(WidgetSetup::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, w)).setup().get()
        val list = (a.findViewById<FrameLayout>(android.R.id.content).getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        assertEquals(6, list.childCount) // title, four tasks, hard moment
        picture(a.window.decorView, "picker", 1080, 1800)
        list.getChildAt(3).performClick()
        assertTrue(a.isFinishing); assertEquals("DSA", shown(w, R.id.title).text)
        assertTrue(Robolectric.buildActivity(WidgetSetup::class.java, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 999)).create().get().isFinishing)
    }

    private fun picture(v: View, name: String, w: Int, h: Int) {
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/pictures").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Leaves pictures in app/build/pictures to look at. */
    private fun sheet(name: String) {
        val s = Store.settle(app)!!; val d = app.resources.displayMetrics.density
        Rules.tap(s, today, "Gym", 1); Rules.tap(s, today, "Water", 1)
        val ids = listOf("Gym", "Water", "DSA", "YouTube", Widgets.HARD).map { add(it) }
        fun draw(step: String) {
            val root = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF4A6070.toInt()) }
            for (wide in listOf(false, true)) for (part in if (wide) ids.chunked(2) else listOf(ids)) root.addView(LinearLayout(app).apply {
                part.forEach { id -> addView(Widgets.views(app, s, id, wide).apply(app, this), LinearLayout.LayoutParams(((if (wide) 200 else 84) * d).toInt(), ((if (wide) 72 else 100) * d).toInt()).apply { setMargins(12, 12, 12, 12) }) }
            })
            picture(root, "$name-$step", (440 * d).toInt(), (400 * d).toInt())
        }
        val list = RozWidget.views(app, s, Store.open(s), 300).apply(app, FrameLayout(app)); picture(list, "$name-list", (180 * d).toInt(), (240 * d).toInt())
        ShadowSettings.setCanDrawOverlays(true)
        for ((i, t) in listOf("DSA" to "After tea. Start from: Problem 3 on the sliding window list, then write the notes for it", "Gym" to "Tap when done").withIndex()) {
            Card.clear(app); Card.show(app, Card.Note(t.first, t.first, t.second, Widgets.icon(app, Rules.item(s, today, t.first)!!), t.first, if (i == 0) "Start 30 min" else "Mark done") {})
            val v = Card.view!!; Card.clear(app)
            v.measure(MeasureSpec.makeMeasureSpec((360 * d).toInt(), MeasureSpec.EXACTLY), 0); picture(v, "$name-card$i", (360 * d).toInt(), v.measuredHeight)
        }
        draw("day"); Rules.start(s, today, "DSA", System.currentTimeMillis()); draw("timer")
    }
    @Test @Config(qualifiers = "xxhdpi") fun `pictures light`() = sheet("light")
    @Test @Config(qualifiers = "night-xxhdpi") fun `pictures dark`() = sheet("dark")
}
