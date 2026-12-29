package com.jayantbaid.roz

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * The part of engine.js that widgets need while the screens are closed: today's list, a tap, and a timer.
 * Works on the saved form of the state. RulesTest runs both and checks that they agree.
 */
object Rules {
    fun objects(a: JSONArray?): List<JSONObject> = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
    private fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }

    fun day(s: JSONObject, k: String): JSONObject? = s.optJSONObject("days")?.optJSONObject(k)
    fun item(s: JSONObject, k: String, id: String) = objects(day(s, k)?.optJSONArray("items")).find { it.getString("id") == id }
    fun task(s: JSONObject, id: String) = objects(s.optJSONArray("tasks")).find { it.getString("id") == id }

    fun target(item: JSONObject) = if (item.optString("type") == "check") 1 else maxOf(1, item.optInt("target", 1))
    private fun rec(day: JSONObject, id: String) = day.optJSONObject("done")?.optJSONObject(id)
    fun count(day: JSONObject, item: JSONObject) = rec(day, item.getString("id"))?.optInt("n") ?: 0
    fun tiny(day: JSONObject, item: JSONObject) = rec(day, item.getString("id"))?.optBoolean("tiny") ?: false
    fun done(day: JSONObject, item: JSONObject) = tiny(day, item) || count(day, item) >= target(item)
    private fun showedUp(day: JSONObject?) = day != null && (day.optBoolean("aff") || objects(day.optJSONArray("items")).any { done(day, it) })

    /** Every packed day as its date, its task list and the numbers saved for it. */
    private fun log(s: JSONObject): List<Triple<String, List<JSONObject>, JSONArray>> {
        val log = s.optJSONObject("log") ?: return emptyList()
        val lists = s.getJSONArray("lists").let { a -> (0 until a.length()).map { objects(a.getJSONArray(it)) } }
        return log.keys().asSequence().map { k -> log.getJSONArray(k).let { Triple(k, lists[it.getInt(0)], it) } }.toList()
    }
    private fun packedDone(e: JSONArray, i: Int, item: JSONObject): Boolean {
        val v = e.optJSONArray(1)?.optInt(i) ?: 0
        return v % 2 == 1 || v / 2 >= target(item)
    }

    private fun doneKeys(s: JSONObject, id: String): Set<String> {
        val days = s.getJSONObject("days")
        val full = days.keys().asSequence().filter { k -> item(s, k, id)?.let { done(days.getJSONObject(k), it) } ?: false }
        val packed = log(s).filter { (_, items, e) -> items.withIndex().any { (i, it) -> it.getString("id") == id && packedDone(e, i, it) } }.map { it.first }
        return full.toSet() + packed
    }

    private fun lastShown(s: JSONObject): String {
        val days = s.getJSONObject("days")
        val full = days.keys().asSequence().filter { showedUp(days.getJSONObject(it)) }.maxOrNull()
        return full ?: log(s).filter { (_, items, e) -> e.optInt(2) != 0 || items.withIndex().any { (i, it) -> packedDone(e, i, it) } }.maxOfOrNull { it.first } ?: ""
    }

    private fun snapshot(s: JSONObject, k: String): JSONArray {
        val out = JSONArray()
        for (t in objects(s.getJSONArray("tasks"))) {
            val end = t.optString("end")
            if (k < t.getString("start") || (end.isNotEmpty() && k >= end)) continue
            val topics = strings(t.optJSONArray("topics"))
            val did = if (t.optBoolean("once") || topics.isNotEmpty()) doneKeys(s, t.getString("id")) else emptySet()
            val days = t.optJSONArray("days")
            if (t.optBoolean("once")) { if (did.isNotEmpty() && k !in did) continue }
            else if (days != null && days.length() > 0 && (0 until days.length()).none { days.getInt(it) == LocalDate.parse(k).dayOfWeek.value % 7 }) continue
            val at = did.count { it < k }
            fun topic(i: Int) = topics[(i + t.optInt("shift")) % topics.size]
            // put() leaves a field out when the value is null, as JSON does with undefined.
            out.put(JSONObject().put("id", t.get("id")).put("name", if (topics.isEmpty()) t.get("name") else topic(at))
                .put("group", if (topics.isEmpty()) "" else t.get("name")).put("next", if (topics.isEmpty()) "" else topic(at + 1))
                .put("color", t.opt("color")).put("icon", t.opt("icon")).put("type", t.opt("type")).put("target", t.opt("target"))
                .put("unit", t.opt("unit")).put("tiny", t.opt("tiny")).put("once", t.optBoolean("once")))
        }
        return out
    }

    /** Makes today's list, so a new day starts even when Roz isn't opened. */
    fun sync(s: JSONObject, today: String) {
        val days = s.getJSONObject("days")
        val y = LocalDate.parse(today).minusDays(1).toString()
        if (!days.has(y) && y >= s.getString("created")) days.put(y, JSONObject().put("items", snapshot(s, y)).put("done", JSONObject()))
        if (!days.has(today)) days.put(today, JSONObject().put("items", JSONArray()).put("done", JSONObject()))
        val d = days.getJSONObject(today)
        val now = snapshot(s, today)
        val ids = objects(now).map { it.getString("id") }
        objects(d.optJSONArray("items")).filter { it.getString("id") !in ids && done(d, it) }.forEach { now.put(it) } // done today, then removed or moved
        d.put("items", now)
        stamp(s, today)
    }

    /** What reminders and the list widget read besides the days themselves. */
    private fun stamp(s: JSONObject, today: String) {
        val main = objects(day(s, today)!!.getJSONArray("items")).filter {
            val t = task(s, it.getString("id"))
            if (t == null) false else if (t.has("extra")) !t.optBoolean("extra") else it.optString("type") != "count"
        }.take(3).map { it.getString("id") }
        s.put("last", lastShown(s)).put("big", JSONArray(main))
    }

    fun low(day: JSONObject, item: JSONObject) = day.optBoolean("low") && item.optString("tiny").isNotEmpty()

    /** The daily goal above the base time, or 0. */
    fun aim(s: JSONObject, item: JSONObject): Int {
        val t = task(s, item.getString("id")) ?: return 0
        val aim = t.optInt("aim")
        return if (t.optString("type") == "time" && aim > t.optInt("target")) aim else 0
    }

    /** Minutes for the next timer, or 0 when the goal is reached. */
    fun minutesLeft(s: JSONObject, day: JSONObject, item: JSONObject): Int {
        val n = count(day, item)
        val g = target(item)
        val a = aim(s, item)
        return if (n < g) g - n else if (a > n) minOf(g, a - n) else 0
    }

    /** The same as pressing the circle beside a task. False when there is nothing to change. */
    fun tap(s: JSONObject, today: String, id: String, now: Long): Boolean {
        val d = day(s, today) ?: return false
        val it = item(s, today, id) ?: return false
        val n = count(d, it)
        val g = target(it)
        val tiny = tiny(d, it)
        if (low(d, it)) { if (tiny) set(d, it, n, false, now) else if (n >= g) set(d, it, 0, false, now) else set(d, it, n, true, now) }
        else if (it.optString("type") == "count") { if (n >= g) return false; set(d, it, n + 1, tiny, now) }
        else set(d, it, if (n >= g || tiny) 0 else maxOf(g, if (it.optString("type") == "time") d.optJSONObject("focus")?.optInt(id) ?: 0 else 0), false, now)
        stamp(s, today)
        return true
    }

    private fun set(day: JSONObject, item: JSONObject, n: Int, tiny: Boolean, now: Long) {
        val done = day.getJSONObject("done")
        val id = item.getString("id")
        if (n <= 0 && !tiny) done.remove(id) else done.put(id, JSONObject().put("n", n).also { if (tiny) it.put("tiny", true) })
        // When it was finished, for quiet times that open early.
        if (!done(day, item)) day.optJSONObject("at")?.remove(id)
        else (day.optJSONObject("at") ?: JSONObject().also { day.put("at", it) }).let { if (!it.has(id)) it.put(id, now) }
    }

    /** Not removed, and not a one-time task that is finished. */
    fun current(s: JSONObject, t: JSONObject) = t.optString("end").isEmpty() && !(t.optBoolean("once") && doneKeys(s, t.getString("id")).isNotEmpty())

    /**
     * When finishing a task opens the apps during a quiet time: 0 for now, null for not today.
     * A task with minutes needs its timer. A tick proves nothing, so any other task opens them after ten minutes.
     */
    fun opensAt(s: JSONObject, today: String, id: String): Long? {
        val d = day(s, today) ?: return null
        // Moved to another day or made easier today: that counts from tomorrow.
        if (s.optJSONObject("hold")?.let { it.optString("day") == today && it.optString("id") == id } == true) return null
        val it = item(s, today, id)
        if (it == null) return if (task(s, id)?.optString("end")?.isEmpty() == true) 0 else null
        if (it.optString("type") == "time") {
            if ((d.optJSONObject("focus")?.optInt(id) ?: 0) >= target(it)) return 0
            if (!tiny(d, it)) return null
        }
        if (!done(d, it)) return null
        val at = d.optJSONObject("at")?.optLong(id) ?: 0
        return if (at == 0L) 0 else at + 10 * 60_000
    }

    fun focus(s: JSONObject): JSONObject? = s.optJSONObject("focus")

    fun running(s: JSONObject) = focus(s)?.isNull("paused") ?: false

    /** Starts the timer for a task, or continues it if it was paused. False when one is running or the goal is reached. */
    fun start(s: JSONObject, today: String, id: String, now: Long): Boolean {
        val d = day(s, today) ?: return false
        val it = item(s, today, id) ?: return false
        if (running(s)) return false
        focus(s)?.let { f ->
            if (f.getString("id") == id) { f.put("end", now + f.getLong("paused")).put("paused", JSONObject.NULL); return true }
            if (!save(s, f, spent(f), now)) return false // another task's paused timer ends here
        }
        val min = minutesLeft(s, d, it)
        if (it.optString("type") != "time" || min == 0) return false
        val block = (s.optJSONArray("block")?.length() ?: 0) > 0
        if (block) s.put("blockOn", true)
        s.put("focus", JSONObject().put("id", id).put("name", it.get("name")).put("color", it.opt("color")).put("key", today)
            .put("min", min).put("end", now + min * 60_000L).put("paused", JSONObject.NULL).put("block", block))
        return true
    }

    private fun spent(f: JSONObject) = ((f.getInt("min") * 60_000L - f.getLong("paused")) / 60_000).toInt()

    /** Saves the minutes of a timer that has run out, or was left paused until its day ended. */
    fun finish(s: JSONObject, today: String, now: Long): Boolean {
        val f = focus(s) ?: return false
        return if (f.isNull("paused")) f.getLong("end") <= now && save(s, f, f.getInt("min"), now)
        else f.getString("key") < today && save(s, f, spent(f), now)
    }

    /** False when the timer's day is already packed away; the app saves it when it is next opened. */
    private fun save(s: JSONObject, f: JSONObject, min: Int, now: Long): Boolean {
        val k = f.getString("key")
        val d = day(s, k) ?: return false
        s.put("focus", JSONObject.NULL)
        if (min > 0) {
            val id = f.getString("id")
            item(s, k, id)?.let { if (it.optString("type") == "time") set(d, it, count(d, it) + min, tiny(d, it), now) }
            val spent = d.optJSONObject("focus") ?: JSONObject().also { d.put("focus", it) }
            spent.put(id, spent.optInt(id) + min)
        }
        return true
    }
}
