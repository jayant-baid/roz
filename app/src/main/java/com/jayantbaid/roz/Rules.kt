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
            fun topic(i: Int) = topics[i % topics.size]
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
        days.getJSONObject(today).put("items", snapshot(s, today))
        stamp(s, today)
    }

    /** What reminders and the list widget read besides the days themselves. */
    private fun stamp(s: JSONObject, today: String) {
        val main = objects(day(s, today)!!.getJSONArray("items")).filter {
            val t = task(s, it.getString("id"))!!
            if (t.has("extra")) !t.optBoolean("extra") else it.optString("type") != "count"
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
    fun tap(s: JSONObject, today: String, id: String): Boolean {
        val d = day(s, today) ?: return false
        val it = item(s, today, id) ?: return false
        val n = count(d, it)
        val g = target(it)
        val tiny = tiny(d, it)
        if (low(d, it)) { if (tiny) set(d, id, n, false) else if (n >= g) set(d, id, 0, false) else set(d, id, n, true) }
        else if (it.optString("type") == "count") { if (n >= g) return false; set(d, id, n + 1, tiny) }
        else set(d, id, if (n >= g || tiny) 0 else maxOf(g, if (it.optString("type") == "time") d.optJSONObject("focus")?.optInt(id) ?: 0 else 0), false)
        stamp(s, today)
        return true
    }

    private fun set(day: JSONObject, id: String, n: Int, tiny: Boolean) {
        val done = day.getJSONObject("done")
        if (n <= 0 && !tiny) done.remove(id) else done.put(id, JSONObject().put("n", n).also { if (tiny) it.put("tiny", true) })
    }

    fun focus(s: JSONObject): JSONObject? = s.optJSONObject("focus")

    /** Starts the timer for a task. False when one is already running or the goal is reached. */
    fun start(s: JSONObject, today: String, id: String, now: Long): Boolean {
        val d = day(s, today) ?: return false
        val it = item(s, today, id) ?: return false
        val min = minutesLeft(s, d, it)
        if (focus(s) != null || it.optString("type") != "time" || min == 0) return false
        val block = (s.optJSONArray("block")?.length() ?: 0) > 0
        if (block) s.put("blockOn", true)
        s.put("focus", JSONObject().put("id", id).put("name", it.get("name")).put("color", it.opt("color")).put("key", today)
            .put("min", min).put("end", now + min * 60_000L).put("paused", JSONObject.NULL).put("block", block))
        return true
    }

    /** Saves the minutes of a timer that has run out. */
    fun finish(s: JSONObject, today: String, now: Long): Boolean {
        val f = focus(s) ?: return false
        if (!f.isNull("paused") || f.getLong("end") > now) return false
        s.put("focus", JSONObject.NULL)
        val k = f.getString("key")
        val d = day(s, k)
        if (d != null && k >= LocalDate.parse(today).minusDays(1).toString()) {
            val id = f.getString("id")
            val min = f.getInt("min")
            item(s, k, id)?.let { if (it.optString("type") == "time") set(d, id, count(d, it) + min, tiny(d, it)) }
            val spent = d.optJSONObject("focus") ?: JSONObject().also { d.put("focus", it) }
            spent.put(id, spent.optInt(id) + min)
        }
        return true
    }
}
