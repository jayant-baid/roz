package com.jayantbaid.roz

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Runs only while a focus timer runs, and covers the apps the user chose. Same method as Stillpoint:
 * Usage Access to see the front app and an overlay to cover it, with no accessibility service, because
 * payment apps refuse to run next to one.
 */
class FocusGuard : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var front: String? = null
    private var lastQuery = 0L
    private var lastOpen = 0L
    private var overlay: View? = null
    private var overlayFor: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (prefs().getLong("early", 0) in 1..System.currentTimeMillis()) { openEarly(this@FocusGuard, 0); Quiet.apply(this@FocusGuard) }
            if (System.currentTimeMillis() >= prefs().getLong("end", 0)) { finish(); return }
            check()
            handler.postDelayed(this, 700)
        }
    }

    private fun prefs() = prefs(this)
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        alive = true
        // Look back far enough to notice a blocked app that was already open.
        lastQuery = System.currentTimeMillis() - 2 * 60 * 60 * 1000L
        goForeground()
        handler.post(tick)
    }

    private fun goForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("focus", "Focus timer", NotificationManager.IMPORTANCE_LOW))
        val end = prefs().getLong("end", 0)
        val note = Notification.Builder(this, "focus").setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(prefs().getString("name", "Focus")).setContentText("Chosen apps are blocked")
            .setWhen(end).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
            .setContentIntent(Reminders.open(this)).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(7, note)
    }

    // Restarted by Android with a null intent if it was killed; the end time is in preferences.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground() // shows the new session's name and end time
        return START_STICKY
    }

    override fun onDestroy() {
        alive = false
        handler.removeCallbacks(tick)
        hide()
        super.onDestroy()
    }

    private fun finish() {
        val p = prefs()
        val timer = if (p.getLong("end", 0) > 0 && !p.getBoolean("quiet", false)) p.getString("name", "Focus") else null
        p.edit().clear().commit()
        Store.settle(this)
        Widgets.refresh(this)
        Quiet.apply(this) // a timer may end inside a quiet time
        // With Roz on screen, the app itself says so, and it hasn't saved the minutes yet that may open the apps.
        if (timer != null && !MainActivity.visible) Reminders.show(this, "focus", "Timer finished", if (quietRunning(this)) "$timer is done. Quiet time goes on until ${quietUntil(this)}." else "$timer is done. Your apps are open again.")
        if (p.getLong("end", 0) > System.currentTimeMillis()) handler.postDelayed(tick, 700) else stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun check() {
        val on = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (!on || !usageAllowed(this) || !Settings.canDrawOverlays(this)) { hide(); return }
        val now = System.currentTimeMillis()
        val events: UsageEvents = getSystemService(UsageStatsManager::class.java).queryEvents(minOf(lastQuery, now) - 2000, now) ?: return
        lastQuery = now
        val e = UsageEvents.Event()
        var newest: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.packageName != "com.android.systemui") newest = e.packageName
        }
        if (newest != null) front = newest
        val pkg = front
        val blocked = prefs().getStringSet("pkgs", emptySet())!!
        if (prefs().getBoolean("quiet", false) && now < prefs().getLong("pass", 0) && now >= hardUntil(this)) { hide(); return }
        if (pkg == null || pkg !in blocked || pkg in neverBlock(this)) { hide(); return }
        if (overlay == null || overlayFor != pkg) { show(pkg); return }
        // The overlay is up, which lets Roz come to the front and so pauses the app underneath.
        val t = SystemClock.elapsedRealtime()
        if (t - lastOpen > 2500) { lastOpen = t; openRoz(pkg) }
    }

    private fun label(pkg: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) { "This app" }

    private fun openRoz(pkg: String) {
        blockedName = label(pkg)
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (e: Exception) { /* tried again shortly */ }
    }

    private fun show(pkg: String) {
        hide()
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val root = object : LinearLayout(this) {
            override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
                if (ev.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(ev)
                if (ev.action == KeyEvent.ACTION_UP) openRoz(pkg)
                return true
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(32), px(32), px(32), px(32))
            setBackgroundColor(Color.BLACK)
            addView(TextView(context).apply { text = "${label(pkg)} is blocked"; textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
            addView(TextView(context).apply { text = quietUntil(context).let { if (it.isEmpty()) "Your focus timer is running." else "It opens again at $it." }; textSize = 16f; setTextColor(0xFF9B9BA3.toInt()); gravity = Gravity.CENTER; setPadding(0, px(10), 0, px(28)) })
            addView(Button(context).apply { text = "Back to focus"; isAllCaps = false; textSize = 17f; setOnClickListener { openRoz(pkg) } })
        }
        val lp = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR, PixelFormat.OPAQUE)
        if (Build.VERSION.SDK_INT >= 30) {
            lp.fitInsetsTypes = 0
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try {
            getSystemService(WindowManager::class.java).addView(root, lp)
            overlay = root
            overlayFor = pkg
        } catch (e: Exception) { /* permission was just switched off */ }
    }

    private fun hide() {
        overlay?.let { try { getSystemService(WindowManager::class.java).removeViewImmediate(it) } catch (e: Exception) { /* already gone */ } }
        overlay = null
        overlayFor = null
    }

    companion object {
        /** The saved end time outlives the service if Android kills it, so this says whether it is really running. */
        @Volatile private var alive = false

        /** Name of the app that was just blocked, for Roz to show once. In memory, so no other app can set it. */
        @Volatile var blockedName: String? = null

        private fun prefs(c: Context) = c.getSharedPreferences("guard", Context.MODE_PRIVATE)

        fun start(c: Context, end: Long, name: String, pkgs: Set<String>, quiet: Boolean = false) {
            prefs(c).edit().remove("early").putBoolean("quiet", quiet).putLong("end", end).putString("name", name).putStringSet("pkgs", pkgs + newBrowsers(c)).commit()
            c.startForegroundService(Intent(c, FocusGuard::class.java))
        }

        /** Ends a focus timer's blocking. A quiet time carries on. */
        fun stop(c: Context) {
            if (quietRunning(c)) return
            halt(c)
            Quiet.apply(c)
        }

        /** Brings a timer's blocking back after a restart or an update. */
        fun resume(c: Context) { if (!alive) c.startForegroundService(Intent(c, FocusGuard::class.java)) }

        fun halt(c: Context) {
            prefs(c).edit().clear().commit()
            c.stopService(Intent(c, FocusGuard::class.java))
        }

        private fun running(c: Context) = prefs(c).getLong("end", 0) > System.currentTimeMillis()
        fun quietRunning(c: Context) = running(c) && prefs(c).getBoolean("quiet", false)
        fun timerRunning(c: Context) = running(c) && !prefs(c).getBoolean("quiet", false)

        /** "9:00 AM" while a quiet time runs, otherwise empty. */
        fun quietUntil(c: Context): String = if (!quietRunning(c)) "" else android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(prefs(c).getLong("early", 0).let { if (it > 0) maxOf(it, hardUntil(c)) else prefs(c).getLong("end", 0) }))

        /** Quiet time ends sooner because its task was finished, at [at]; 0 for no change. */
        fun openEarly(c: Context, at: Long) { if (prefs(c).getLong("early", 0) != at) prefs(c).edit().putLong("early", at).commit() }

        fun alreadyQuiet(c: Context, end: Long, pkgs: Set<String>) = alive && quietRunning(c) && prefs(c).getLong("end", 0) == end && prefs(c).getStringSet("pkgs", emptySet())!!.containsAll(pkgs)

        // Kept apart from "guard", which is cleared whenever blocking ends.
        private fun limits(c: Context) = c.getSharedPreferences("limits", Context.MODE_PRIVATE)
        fun hardUntil(c: Context) = limits(c).getLong("hard", 0)

        /** Fifteen minutes with the chosen apps closed and no passes. */
        fun hardMoment(c: Context) {
            limits(c).edit().putLong("hard", System.currentTimeMillis() + 15 * 60_000).commit()
            Quiet.apply(c)
            Widgets.refresh(c)
            // The widget counts down, so it needs drawing again at the end.
            c.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, hardUntil(c) + 500, Reminders.alarm(c, "hardend"))
        }

        /** Two passes for each quiet time, told apart by when it ends. */
        fun passesLeft(c: Context): Int {
            val used = if (limits(c).getLong("passFor", 0) == prefs(c).getLong("end", 0)) limits(c).getInt("passes", 0) else 0
            return (2 - used).coerceAtLeast(0)
        }

        fun pass(c: Context): Boolean {
            val left = passesLeft(c)
            if (left == 0 || !quietRunning(c)) return false
            limits(c).edit().putLong("passFor", prefs(c).getLong("end", 0)).putInt("passes", 3 - left).commit()
            prefs(c).edit().putLong("pass", System.currentTimeMillis() + 10 * 60_000).commit()
            return true
        }

        /** Browsers installed after Roz first looked are always blocked. */
        private fun newBrowsers(c: Context): Set<String> {
            val now = handlers(c, Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE))
            val known = limits(c).getStringSet("browsers", null)
            if (known == null) { limits(c).edit().putStringSet("browsers", now).commit(); return emptySet() }
            return now - known
        }

        fun usageAllowed(c: Context): Boolean {
            val ops = c.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }

        fun grant(c: Context, kind: String) {
            val action = if (kind == "usage") Settings.ACTION_USAGE_ACCESS_SETTINGS else Settings.ACTION_MANAGE_OVERLAY_PERMISSION
            try { c.startActivity(Intent(action, Uri.parse("package:${c.packageName}"))) } catch (e: Exception) { c.startActivity(Intent(action)) }
        }

        private fun handlers(c: Context, i: Intent) = c.packageManager.queryIntentActivities(i, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()

        /** Phone, home screen, settings and Roz itself always stay open. */
        fun neverBlock(c: Context): Set<String> = handlers(c, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) +
            setOfNotNull(c.packageName, "com.android.settings", "com.android.systemui", c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage)

        private val SOCIAL = setOf("com.instagram.android", "com.instagram.barcelona", "com.google.android.youtube", "com.linkedin.android", "com.facebook.katana", "com.facebook.lite",
            "com.twitter.android", "com.snapchat.android", "com.reddit.frontpage", "com.pinterest", "com.discord", "com.quora.android", "in.mohalla.sharechat", "in.mohalla.video", "com.zhiliaoapp.musically", "app.revanced.android.youtube")

        /** Apps with a launcher icon, social media and browsers flagged. Slow: call off the main thread. */
        fun apps(c: Context): String {
            val pm = c.packageManager
            val never = neverBlock(c)
            val browsers = handlers(c, Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE))
            val out = JSONArray()
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .distinctBy { it.activityInfo.packageName }.filter { it.activityInfo.packageName !in never }
                .sortedBy { it.loadLabel(pm).toString().lowercase() }.forEach {
                    val pkg = it.activityInfo.packageName
                    val bmp = Bitmap.createBitmap(84, 84, Bitmap.Config.ARGB_8888)
                    it.loadIcon(pm).apply { setBounds(0, 0, 84, 84) }.draw(Canvas(bmp))
                    val png = ByteArrayOutputStream().also { s -> bmp.compress(Bitmap.CompressFormat.PNG, 100, s) }.toByteArray()
                    out.put(JSONObject().put("pkg", pkg).put("label", it.loadLabel(pm).toString()).put("suggest", pkg in SOCIAL || pkg in browsers)
                        .put("icon", "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP)))
                }
            return out.toString()
        }
    }
}
