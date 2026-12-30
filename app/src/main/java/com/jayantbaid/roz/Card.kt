package com.jayantbaid.roz

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A reminder drawn at the top of the screen. Some phones, the owner's among them, have pop-up notifications switched
 * off, so a notification there is only a sound and a small icon. The notification is still posted and stays behind.
 */
object Card {
    private const val SHOWN = 30_000L
    /** Between two cards, and before a new one takes a tap: a double tap must not reach the next task. */
    private const val PAUSE = 600L

    /** [act] is what the main button does. Without one, it opens Roz. */
    class Note(val id: String, val title: String, val text: String, val icon: Bitmap? = null, val at: String = "", val button: String = "Open Roz", val act: (() -> Unit)? = null)

    private val handler = Handler(Looper.getMainLooper())
    private val waiting = ArrayDeque<Note>()
    private var note: Note? = null
    internal var view: View? = null
        private set
    private var away: Runnable? = null
    private var coming: Runnable? = null
    private var since = 0L

    /** Only when someone is looking: screen on and unlocked, Roz itself not open, no call and no Do Not Disturb. */
    fun can(c: Context) = Settings.canDrawOverlays(c) && !MainActivity.visible &&
        c.getSystemService(PowerManager::class.java).isInteractive && !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        c.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL &&
        c.getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it == NotificationManager.INTERRUPTION_FILTER_ALL || it == NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    /** False if it can't be drawn. Reminders that come together are shown one after another. */
    fun show(context: Context, n: Note): Boolean {
        val c = context.applicationContext
        if (!can(c)) return false
        if (note?.id == n.id && note?.title == n.title) return true // a timer's end is told twice, by its alarm and by the blocker
        waiting.removeAll { it.id == n.id }
        if (coming != null || view != null && note?.id != n.id) { waiting.addLast(n); return true }
        remove(c)
        return draw(c, n)
    }

    /** The reminder is dealt with elsewhere, such as from a widget. */
    fun hide(context: Context, id: String) {
        waiting.removeAll { it.id == id }
        if (note?.id == id) next(context.applicationContext)
    }

    /** Roz was opened, which says all of it. */
    fun clear(context: Context) { waiting.clear(); remove(context.applicationContext) }

    val ids: List<String> get() = listOfNotNull(note?.id) + waiting.map { it.id }

    private fun next(c: Context) {
        remove(c)
        if (waiting.isEmpty()) return
        coming = Runnable {
            coming = null
            val n = waiting.removeFirstOrNull()
            if (n != null && !(can(c) && draw(c, n))) waiting.clear()
        }.also { handler.postDelayed(it, PAUSE) }
    }

    private fun remove(c: Context) {
        away?.let { handler.removeCallbacks(it) }; away = null
        coming?.let { handler.removeCallbacks(it) }; coming = null
        view?.let { try { c.getSystemService(WindowManager::class.java).removeViewImmediate(it) } catch (e: Exception) { /* already gone */ } }
        view = null; note = null
    }

    private fun ready() = SystemClock.uptimeMillis() - since >= PAUSE

    private fun draw(c: Context, n: Note): Boolean {
        val d = c.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val ink = c.getColor(R.color.ink); val dim = c.getColor(R.color.dim)
        fun open() { try { c.startActivity(Intent(c, MainActivity::class.java).setAction(n.at.ifEmpty { null }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (e: Exception) { /* the notification still opens it */ } }
        fun button(label: String, fill: Int, color: Int, press: () -> Unit) = TextView(c).apply {
            text = label; textSize = 15f; setTextColor(color); typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); gravity = Gravity.CENTER; maxLines = 1
            minHeight = px(48); isClickable = true; isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x3385858D), GradientDrawable().apply { cornerRadius = 24 * d; setColor(fill) }, null)
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(v: View, i: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.Button" }
            }
            setOnClickListener { if (ready()) press() }
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(12))
            background = GradientDrawable().apply { cornerRadius = 28 * d; setColor(c.getColor(R.color.card)); setStroke(px(1), 0x3385858D) }
            setOnClickListener { if (ready()) { open(); next(c) } }
            addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                n.icon?.let { addView(ImageView(c).apply { setImageBitmap(it) }, LinearLayout.LayoutParams(px(44), px(44)).apply { marginEnd = px(14) }) }
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(c).apply { id = R.id.title; text = n.title; textSize = 18f; setTextColor(ink); typeface = android.graphics.Typeface.DEFAULT_BOLD; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    if (n.text.isNotEmpty()) addView(TextView(c).apply { id = R.id.text; text = n.text; textSize = 14f; setTextColor(dim); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(LinearLayout(c).apply {
                addView(button("Not now", 0, ink) { next(c) }.apply { id = R.id.more }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) })
                // Acts before the card goes: Android lets an app with something on screen start its blocker.
                addView(button(n.button, ink, c.getColor(R.color.bg)) { if (n.act != null) n.act.invoke() else open(); if (note === n) next(c) }.apply { id = R.id.tick }, LinearLayout.LayoutParams(0, -2, 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
        }
        val lp = WindowManager.LayoutParams(minOf(c.resources.displayMetrics.widthPixels - px(24), px(420)), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = px(8); windowAnimations = android.R.style.Animation_Toast; title = "Roz reminder"
        }
        try { c.getSystemService(WindowManager::class.java).addView(root, lp) } catch (e: Exception) { return false }
        view = root; note = n; since = SystemClock.uptimeMillis()
        away = Runnable { next(c) }.also { handler.postDelayed(it, SHOWN) }
        return true
    }
}
