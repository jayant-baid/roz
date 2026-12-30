package com.jayantbaid.roz

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Shared by both widgets: which task each one shows, how it is drawn, and what a tap does. */
object Widgets {
    /** Stands in for a task: closes the chosen apps for 15 minutes. */
    const val HARD = "#hard"
    private const val TAP_WHEN_DONE = "Tap when done"

    // The same colours, in the same order, as app.js.
    private val COLORS = intArrayOf(0xFFF4623A.toInt(), 0xFF2F8FEF.toInt(), 0xFF8B6CF0.toInt(), 0xFFE5484D.toInt(), 0xFF2BA471.toInt(), 0xFFD99A1C.toInt(), 0xFFDD5A9E.toInt(), 0xFF1AA3A8.toInt())
    private const val GREY = 0xFF85858D.toInt()

    private fun prefs(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun assign(c: Context, widget: Int, task: String) = prefs(c).edit().putString("$widget", task).commit()
    fun forget(c: Context, widget: Int) = prefs(c).edit().remove("$widget").commit()

    fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, TaskWidget::class.java)) ?: IntArray(0)

    /** Draws every widget from what is saved now. Changes nothing. */
    fun refresh(c: Context, saved: JSONObject? = null) {
        val state = saved ?: try { JSONObject(Store.read(c)) } catch (e: Exception) { null }
        RozWidget.refresh(c, state)
        if (state != null) try { Reminders.tidy(c, state) } catch (e: Exception) { /* only leaves a reminder up */ }
        val manager = AppWidgetManager.getInstance(c) ?: return
        for (id in ids(c)) manager.updateAppWidget(id, views(c, state, id, manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= 150))
    }

    fun canBlock(c: Context, state: JSONObject) = (state.optJSONArray("block")?.length() ?: 0) > 0 && FocusGuard.usageAllowed(c) && Settings.canDrawOverlays(c)

    /** A tap, with Roz closed. [tick] marks a timed task done instead of starting its timer. */
    fun tap(c: Context, task: String, tick: Boolean) {
        if (task == HARD) { FocusGuard.hardMoment(c); return }
        c.getSystemService(android.app.NotificationManager::class.java).cancel(task, 0)
        var started = false
        val state = Store.settle(c) { s, today ->
            val timed = Rules.item(s, today, task)?.let { it.optString("type") == "time" && !Rules.low(Rules.day(s, today)!!, it) } ?: false
            val paused = !Rules.running(s) && Rules.focus(s)?.optString("id") == task
            val now = System.currentTimeMillis()
            if ((timed || paused) && !tick) started = Rules.start(s, today, task, now) else Rules.tap(s, today, task, now)
        }
        val focus = state?.let { Rules.focus(it) }
        if (started && focus != null) {
            Reminders.focus(c, focus.getLong("end"), focus.getString("name"))
            if (canBlock(c, state)) try {
                FocusGuard.start(c, focus.getLong("end"), focus.getString("name"), state.getJSONArray("block").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
            } catch (e: Exception) { /* Android refused the blocker; the timer itself still runs */ }
        } else Quiet.apply(c) // ticking a task may open the apps
        Card.hide(c, task) // only now: with a card on screen, Android lets the blocker start
        refresh(c, state)
    }

    private fun act(c: Context, action: String, task: String, mutable: Boolean = false): PendingIntent = PendingIntent.getBroadcast(
        c, "$action$task".hashCode(), Intent(c, TaskWidget::class.java).setAction(action).putExtra("task", task),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE)

    fun tapIntent(c: Context, task: String) = act(c, TaskWidget.TAP, task)

    private fun setup(c: Context, widget: Int): PendingIntent = PendingIntent.getActivity(
        c, widget, Intent(c, WidgetSetup::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Asks the home screen to add a widget. The home screen fills in which one it made, so that intent has to be mutable. */
    fun pin(c: Context, task: String): Boolean {
        val m = AppWidgetManager.getInstance(c) ?: return false
        if (!m.isRequestPinAppWidgetSupported) return false
        return if (task.isEmpty()) m.requestPinAppWidget(ComponentName(c, RozWidget::class.java), null, null)
        else m.requestPinAppWidget(ComponentName(c, TaskWidget::class.java), null, act(c, TaskWidget.PINNED, task, true))
    }

    /** What one widget shows. [until] is when a countdown ends. */
    private class Look(val name: String, val text: String, val click: PendingIntent, val icon: String = "target", val color: Int = GREY,
                       val part: Float = 0f, val done: Boolean = false, val until: Long = 0, val tick: PendingIntent? = null, val short: String = text)

    private fun look(c: Context, s: JSONObject?, widget: Int): Look =
        prefs(c).getString("$widget", null)?.let { look(c, s, it, widget) } ?: Look("Choose a task", "Tap to set up", setup(c, widget))

    private fun look(c: Context, s: JSONObject?, id: String, widget: Int): Look {
        if (s == null) return Look("Roz", "Tap to open", Reminders.open(c))
        if (id == HARD) {
            val until = FocusGuard.hardUntil(c)
            return when {
                !canBlock(c, s) -> Look("Hard moment", "Choose apps first", Reminders.open(c, MainActivity.APPS), "heart")
                until > System.currentTimeMillis() -> Look("Apps closed", "", act(c, TaskWidget.TAP, id), "heart", COLORS[3], 1f, until = until)
                else -> Look("Hard moment", "Close my apps", act(c, TaskWidget.TAP, id), "heart", COLORS[3], short = "Close apps")
            }
        }
        val today = Store.today().toString()
        val t = Rules.task(s, id)
        if (t == null || t.optString("end").isNotEmpty()) return Look("Task removed", "Tap to change", setup(c, widget))
        val it = Rules.item(s, today, id)
        val d = Rules.day(s, today)
        val open = Reminders.open(c, id)
        if (it == null || d == null) return Look(t.getString("name"), if (Store.waiting(s)) "Not started yet" else if (t.optBoolean("once")) "Done" else "Not today", open, t.optString("icon"))

        val n = Rules.count(d, it)
        val g = Rules.target(it)
        val done = Rules.done(d, it)
        val aim = Rules.aim(s, it)
        val low = Rules.low(d, it)
        val left = Rules.minutesLeft(s, d, it)
        val type = it.optString("type")
        val color = COLORS[Math.abs(it.optInt("color")) % COLORS.size]
        val focus = Rules.focus(s)
        val tap = act(c, TaskWidget.TAP, id)
        if (focus != null && focus.optString("id") == id) {
            val end = if (focus.isNull("paused")) focus.getLong("end") else 0
            return Look(it.getString("name"), if (end == 0L) "Paused" else "", if (end == 0L) tap else Reminders.open(c, MainActivity.TIMER), "play", color, 1f, until = end)
        }
        val text = when {
            Rules.tiny(d, it) && n < g -> "Small version done"
            low && !done -> it.getString("tiny")
            type == "count" -> "$n of $g ${it.optString("unit")}".trim()
            type == "time" && done -> if (aim > n) "$n of $aim min" else "Done"
            type == "time" -> if (n > 0) "$n of $g min" else "$g min"
            done -> "Done"
            else -> t.optString("cue").ifEmpty { TAP_WHEN_DONE }
        }
        val click = when {
            type == "time" && !low -> if (Rules.running(s)) Reminders.open(c, MainActivity.TIMER) else if (left > 0) tap else open
            type == "count" && n >= g && !low -> open
            else -> tap
        }
        return Look(it.getString("name"), text, click, it.optString("icon"), color, if (done) 1f else n.toFloat() / g, done,
            tick = if (type == "time" && !low && !done) act(c, TaskWidget.TICK, id) else null,
            short = if (type == "count" && text.startsWith("$n of")) "$n of $g" else if (text == TAP_WHEN_DONE) "To do" else text)
    }

    fun views(c: Context, state: JSONObject?, widget: Int, wide: Boolean): RemoteViews {
        val l = try { look(c, state, widget) } catch (e: Exception) { Look("Roz", "Tap to open", Reminders.open(c)) }
        return draw(c, l, if (wide) R.layout.task_wide else R.layout.task_small, wide)
    }

    /** One line of the list widget. In a [narrow] one the note goes under the name, or it would leave the name no room. */
    fun row(c: Context, state: JSONObject?, task: String, narrow: Boolean): RemoteViews {
        val l = try { look(c, state, task, 0) } catch (e: Exception) { Look("Roz", "Tap to open", Reminders.open(c)) }
        return draw(c, l, if (narrow) R.layout.list_row_small else R.layout.list_row, false, 28)
    }

    private fun draw(c: Context, l: Look, layout: Int, wide: Boolean, dp: Int = 80): RemoteViews {
        return RemoteViews(c.packageName, layout).apply {
            setImageViewBitmap(R.id.mark, mark(c, l, dp))
            setTextViewText(R.id.title, l.name)
            setTextViewText(R.id.text, if (wide) l.text else l.short)
            setViewVisibility(R.id.text, if (l.until > 0) View.GONE else View.VISIBLE)
            setViewVisibility(R.id.clock, if (l.until > 0) View.VISIBLE else View.GONE)
            setChronometer(R.id.clock, SystemClock.elapsedRealtime() + l.until - System.currentTimeMillis(), null, l.until > 0)
            setContentDescription(R.id.root, "${l.name}, ${l.text.ifEmpty { "running" }}")
            setOnClickPendingIntent(R.id.root, l.click)
            if (wide) {
                setViewVisibility(R.id.tick, if (l.tick != null) View.VISIBLE else View.GONE)
                setContentDescription(R.id.tick, "Mark ${l.name} done")
                l.tick?.let { setOnClickPendingIntent(R.id.tick, it) }
            }
        }
    }

    fun icon(c: Context, name: String): Int =
        c.resources.getIdentifier("w_" + name.replace('-', '_'), "drawable", c.packageName).takeIf { it != 0 } ?: R.drawable.w_target

    /** The task's icon in its ring, for a reminder. */
    fun icon(c: Context, it: JSONObject): Bitmap = mark(c, Look("", "", Reminders.open(c), it.optString("icon"), COLORS[Math.abs(it.optInt("color")) % COLORS.size]), 44)

    /** A ring that fills up around the task's icon, and a solid circle with a tick when done. Reads on light and dark. */
    private fun mark(c: Context, l: Look, dp: Int): Bitmap {
        val size = (dp * c.resources.displayMetrics.density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = size * .085f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = w }
        fun glyph(res: Int, tint: Int, part: Float) = c.getDrawable(res)!!.mutate().run {
            val m = (size * (1 - part) / 2).toInt()
            setTint(tint); setBounds(m, m, size - m, size - m); draw(canvas)
        }
        if (l.done) {
            p.color = l.color
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, p)
            glyph(R.drawable.w_check, 0xFFFFFFFF.toInt(), .5f)
            return bmp
        }
        p.style = Paint.Style.STROKE
        p.color = 0x3385858D
        canvas.drawCircle(size / 2f, size / 2f, (size - w) / 2, p)
        p.color = l.color
        if (l.part > 0) canvas.drawArc(w / 2, w / 2, size - w / 2, size - w / 2, -90f, 360 * minOf(1f, l.part), false, p)
        glyph(icon(c, l.icon), l.color, .5f)
        return bmp
    }
}

/** One task, or Hard moment. A tap ticks it, adds one, or starts its timer, without opening Roz. */
class TaskWidget : AppWidgetProvider() {
    override fun onReceive(c: Context, i: Intent) {
        val task = i.getStringExtra("task")
        when (i.action) {
            TAP, TICK -> if (task != null) Widgets.tap(c, task, i.action == TICK)
            PINNED -> {
                val widget = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
                if (task != null && widget in Widgets.ids(c)) { Widgets.assign(c, widget, task); Widgets.refresh(c, Store.settle(c)) }
            }
            else -> super.onReceive(c, i)
        }
    }

    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { Reminders.afterRestart(c); Widgets.refresh(c, Store.settle(c)) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = Widgets.refresh(c)
    override fun onDeleted(c: Context, ids: IntArray) = ids.forEach { Widgets.forget(c, it) }

    companion object {
        const val TAP = "tap"
        const val TICK = "tick"
        const val PINNED = "pinned"
    }
}

/** Asks which task a new widget is for. */
class WidgetSetup : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(RESULT_CANCELED, result)
        if (widget !in Widgets.ids(this)) { finish(); return }
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(20), 0, px(20)) }
        fun text(s: String, size: Float, color: Int) = TextView(this).apply { text = s; textSize = size; setTextColor(getColor(color)) }
        fun row(name: String, about: String, icon: String, task: String) = list.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(68)
            setPadding(px(20), px(8), px(20), px(8))
            val ripple = android.util.TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
            setBackgroundResource(ripple.resourceId)
            addView(ImageView(context).apply { setImageResource(Widgets.icon(context, icon)); setColorFilter(getColor(R.color.ink)) }, px(26), px(26))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(18), 0, 0, 0)
                addView(text(name, 17f, R.color.ink))
                addView(text(about, 14f, R.color.dim))
            })
            setOnClickListener {
                Widgets.assign(context, widget, task)
                Widgets.refresh(context, Store.settle(context))
                setResult(RESULT_OK, result)
                finish()
            }
        })
        val state = Store.settle(this)
        list.addView(text(if (state == null) "Open Roz once first" else "Choose a task", 24f, R.color.ink).apply { setPadding(px(20), 0, px(20), px(12)) })
        if (state != null) {
            Rules.objects(state.optJSONArray("tasks")).filter { Rules.current(state, it) }.forEach {
                row(it.getString("name"), when (it.optString("type")) { "time" -> "Tap starts the timer"; "count" -> "Tap adds one"; else -> "Tap marks it done" }, it.optString("icon"), it.getString("id"))
            }
            row("Hard moment", "Tap closes your blocked apps for 15 minutes", "heart", Widgets.HARD)
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(list) })
    }
}
