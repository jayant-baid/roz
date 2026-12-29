package com.jayantbaid.roz

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Every week, month or three months, writes everything to one file the user chose, which may be in Google Drive. Roz has no internet
 * access: Android hands it that single file, and the app that owns the place does any uploading.
 */
object Backup {
    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    const val FLAGS = ACCESS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION

    private fun prefs(c: Context) = c.getSharedPreferences("backup", Context.MODE_PRIVATE)

    /** For the settings screen. */
    fun status(c: Context): String = prefs(c).let {
        JSONObject().put("on", it.contains("to")).put("last", it.getString("last", "")).put("failed", it.getBoolean("failed", false))
            .put("every", every(c)).put("place", place(c)).toString()
    }

    /** Days between backups. */
    private fun every(c: Context) = prefs(c).getInt("every", 7)
    fun setEvery(c: Context, days: Int) { if (days in listOf(7, 30, 90)) prefs(c).edit().putInt("every", days).commit() }

    /** The name of the app that keeps the file, such as Drive. */
    private fun place(c: Context): String {
        val to = Uri.parse(prefs(c).getString("to", null) ?: return "")
        if (to.authority?.startsWith("com.android.providers.downloads") == true) return "Downloads on this phone"
        if (to.authority?.startsWith("com.android.externalstorage") == true) return "this phone's storage"
        return c.packageManager.resolveContentProvider(to.authority ?: return "", 0)?.loadLabel(c.packageManager)?.toString() ?: ""
    }

    /** Forgets the place and what happened there, but not how often. */
    private fun clear(c: Context) = every(c).let { prefs(c).edit().clear().putInt("every", it) }

    /** Starts regular backups to [to]. False when that place won't let Roz come back to it later. */
    fun choose(c: Context, to: Uri): Boolean {
        try { c.contentResolver.takePersistableUriPermission(to, ACCESS) } catch (e: SecurityException) { return false }
        val old = prefs(c).getString("to", null)
        if (old != null && old != "$to") release(c, old)
        clear(c).putString("to", "$to").commit()
        return true
    }

    fun off(c: Context) {
        prefs(c).getString("to", null)?.let { release(c, it) }
        clear(c).commit()
    }

    private fun release(c: Context, uri: String) {
        try { c.contentResolver.releasePersistableUriPermission(Uri.parse(uri), ACCESS) } catch (e: SecurityException) { /* already gone */ }
    }

    /** The saved state was unreadable and a new one is starting: never write that over a good backup. */
    fun stop(c: Context) { if (prefs(c).contains("to")) { off(c); prefs(c).edit().putBoolean("failed", true).commit() } }

    /** It is time again, or the last try failed. */
    fun due(c: Context): Boolean {
        val p = prefs(c)
        if (!p.contains("to")) return false
        val last = try { LocalDate.parse(p.getString("last", "")) } catch (e: Exception) { return true }
        return p.getBoolean("failed", false) || ChronoUnit.DAYS.between(last, Store.today()) !in 0 until every(c)
    }

    /** Writes the file and reads it back. Slow when it is online, so never on the main thread. */
    @Synchronized fun run(c: Context): Boolean {
        val p = prefs(c)
        val to = Uri.parse(p.getString("to", null) ?: return false)
        val ok = try {
            val data = Store.read(c)
            JSONObject(data).getJSONArray("tasks") // never replace a good backup with something empty or broken
            val bytes = data.toByteArray()
            c.contentResolver.openOutputStream(to, "wt")!!.use { it.write(bytes) }
            c.contentResolver.openInputStream(to)!!.use { it.readBytes() }.contentEquals(bytes)
        } catch (e: Exception) { false }
        if (p.getString("to", null) != "$to") return ok // changed or switched off meanwhile
        val before = p.getBoolean("failed", false)
        p.edit().putBoolean("failed", !ok).apply { if (ok) putString("last", Store.today().toString()) }.commit()
        if (!ok && !before) Reminders.show(c, "backup", "Backup didn't work", "Roz will try again tomorrow. To change the place, open Settings in Roz.")
        return ok
    }
}
