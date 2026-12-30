package com.jayantbaid.roz

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONObject

/** Shows the bundled screens. The app has no internet permission, so nothing can leave the phone from here. */
class MainActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Reminders.channel(this)
        val frame = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.bg)) }
        web = WebView(this).apply {
            setBackgroundColor(getColor(R.color.bg))
            settings.javaScriptEnabled = true
            settings.textZoom = 100
            overScrollMode = WebView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
            }
            addJavascriptInterface(Bridge(), "RozNative")
        }
        frame.addView(web)
        // Android 15+ draws under the system bars, so keep content (and the keyboard) out of them.
        frame.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(i.left, i.top, i.right, i.bottom)
                WindowInsets.CONSUMED
            } else v.onApplyWindowInsets(insets)
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(frame)
        live = java.lang.ref.WeakReference(this)
        if (state == null) place(intent)
        web.loadUrl("file:///android_asset/index.html")
        Reminders.afterRestart(this)
        Reminders.scheduleAll(this)
        if (Backup.due(this)) Thread { Backup.run(applicationContext) }.start()
    }

    /** Saves a backup now and tells the settings screen how it went. */
    private fun backUp() = Thread {
        val ok = Backup.run(applicationContext)
        runOnUiThread { if (!isDestroyed) js("rozAuto", if (ok) "Backup saved" else "The backup could not be saved there. Try another place.") }
    }.start()

    private fun place(i: Intent) {
        if (i.action != Intent.ACTION_MAIN && i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) openAt = i.action
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        place(i)
    }

    override fun onStart() { super.onStart(); visible = true; Card.clear(this) }

    override fun onStop() { visible = false; super.onStop() }

    override fun onResume() {
        super.onResume()
        web.evaluateJavascript("window.rozOpen && rozOpen()", null)
        FocusGuard.blockedName?.let { name ->
            FocusGuard.blockedName = null
            web.evaluateJavascript("window.rozBlocked && rozBlocked(${JSONObject.quote(name)})", null)
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Still the simplest back handling for a single-screen app")
    override fun onBackPressed() {
        web.evaluateJavascript("window.rozBack ? rozBack() : false") { if (it != "true") moveTaskToBack(true) }
    }

    private fun js(fn: String, arg: String) = web.evaluateJavascript("$fn(${JSONObject.quote(arg)})", null)

    @Deprecated("Activity result API would need an extra library")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        val uri: Uri = data?.data ?: return
        if (result != RESULT_OK) return
        try {
            if (code == EXPORT) {
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("no stream")
                out.use { it.write(Store.read(this).toByteArray()) }
                js("rozToast", "Backup saved")
            } else if (code == AUTO) {
                if (Backup.choose(this, uri)) backUp() else js("rozAuto", "That place can't be used for automatic backups. Try another one.")
            } else if (code == IMPORT) {
                val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
                val bytes = input.use { s ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val n = s.read(chunk)
                        if (n < 0) break
                        buffer.write(chunk, 0, n)
                        if (buffer.size() > MAX_IMPORT) break
                    }
                    buffer.toByteArray()
                }
                if (bytes.size > MAX_IMPORT) js("rozToast", "That file is too big to be a Roz backup.")
                else js("rozImport", String(bytes))
            }
        } catch (e: Exception) {
            js("rozToast", if (code == EXPORT) "The backup could not be saved. Try another folder." else "That file could not be opened.")
        }
    }

    private fun pick(intent: Intent, code: Int) = runOnUiThread {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), code)
        } catch (e: Exception) {
            js("rozToast", "No file app found on this phone.")
        }
    }

    inner class Bridge {
        @JavascriptInterface fun load(): String = Store.load(this@MainActivity)

        /** False when a widget changed something first; the screens then load again. */
        @JavascriptInterface fun save(json: String): Boolean {
            try {
                if (!Store.save(this@MainActivity, json)) return false
                Widgets.refresh(this@MainActivity)
                if (json.contains("\"unlock\":")) Quiet.apply(this@MainActivity) // ticking that task opens the apps
            } catch (e: Exception) {
                runOnUiThread { js("rozToast", "Could not save. Check that the phone has free storage.") }
            }
            return true
        }

        /** Where a widget asked to open, once. */
        @JavascriptInterface fun openAt(): String = openAt.orEmpty().also { openAt = null }

        @JavascriptInterface fun keepBad() = Store.keepBad(this@MainActivity)

        @JavascriptInterface fun buzz(ms: Int) {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(ms.toLong().coerceIn(1, 1000), VibrationEffect.DEFAULT_AMPLITUDE))
        }

        @JavascriptInterface fun awake(on: Boolean) = runOnUiThread {
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        @JavascriptInterface fun focusAlarm(at: Double, name: String) = Reminders.focus(this@MainActivity, at.toLong(), name)

        @JavascriptInterface fun perms(): String = JSONObject()
            .put("usage", FocusGuard.usageAllowed(this@MainActivity))
            .put("overlay", android.provider.Settings.canDrawOverlays(this@MainActivity)).toString()

        @JavascriptInterface fun grant(kind: String) = runOnUiThread { FocusGuard.grant(this@MainActivity, kind) }

        @JavascriptInterface fun guardStart(end: Double, name: String, pkgs: String) {
            val a = org.json.JSONArray(pkgs)
            FocusGuard.start(this@MainActivity, end.toLong(), name, (0 until a.length()).map { a.getString(it) }.toSet())
        }

        @JavascriptInterface fun guardStop() = FocusGuard.stop(this@MainActivity)

        @JavascriptInterface fun quietUntil(): String = FocusGuard.quietUntil(this@MainActivity)

        @JavascriptInterface fun quietPass(): Boolean = FocusGuard.pass(this@MainActivity)

        @JavascriptInterface fun passesLeft(): Int = FocusGuard.passesLeft(this@MainActivity)

        @JavascriptInterface fun hardMoment() = FocusGuard.hardMoment(this@MainActivity)

        @JavascriptInterface fun hardOn(): Boolean = FocusGuard.hardUntil(this@MainActivity) > System.currentTimeMillis()

        @JavascriptInterface fun listApps() {
            Thread {
                val list = FocusGuard.apps(this@MainActivity)
                runOnUiThread { if (!isDestroyed) js("rozApps", list) }
            }.start()
        }

        @JavascriptInterface fun reschedule() = Reminders.scheduleAll(this@MainActivity)

        @JavascriptInterface fun askNotify() = runOnUiThread {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        @Suppress("UNUSED_PARAMETER")
        @JavascriptInterface fun exportFile(name: String, json: String) =
            pick(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), EXPORT)

        /** Adds the widget for one task, or the list of today's tasks when [task] is empty. */
        @JavascriptInterface fun pinWidget(task: String) = runOnUiThread {
            if (!Widgets.pin(this@MainActivity, task)) js("rozToast", "Long-press your home screen and choose Widgets.")
        }

        /** True when this phone didn't let Roz start by itself after its last restart. */
        @JavascriptInterface fun missedRestart(): Boolean = Reminders.missedRestart(this@MainActivity)

        @JavascriptInterface fun appSettings() = runOnUiThread {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        @JavascriptInterface fun autoBackup(): String = Backup.status(this@MainActivity)

        @JavascriptInterface fun autoChoose() =
            pick(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, "roz-backup.json").addFlags(Backup.FLAGS), AUTO)

        @JavascriptInterface fun autoNow() = backUp()

        @JavascriptInterface fun autoEvery(days: Int) = Backup.setEvery(this@MainActivity, days)

        @JavascriptInterface fun autoOff() = Backup.off(this@MainActivity)

        @JavascriptInterface fun importFile() = pick(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), IMPORT)
    }

    companion object {
        private const val EXPORT = 10
        private const val IMPORT = 11
        private const val AUTO = 12
        private const val MAX_IMPORT = 10_000_000

        /** Places a widget can open, besides a task's own page. */
        const val TIMER = "#timer"
        const val APPS = "#apps"

        @Volatile var visible = false
            private set
        @Volatile private var openAt: String? = null
        private var live = java.lang.ref.WeakReference<MainActivity>(null)

        /** Tells screens that are still open in the background to read the saved state again. */
        fun reload() { live.get()?.let { a -> a.runOnUiThread { if (!a.isDestroyed) a.web.evaluateJavascript("window.rozReload && rozReload()", null) } } }
    }
}
