package com.jayantbaid.roz

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/** Rules.kt repeats some of engine.js. This runs both on the same random states. Needs node. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RulesTest {
    private fun node(arg: String, input: String = ""): String {
        val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "test/parity.cjs") }.first { it.exists() }
        val from = File.createTempFile("roz", ".json").apply { writeText(input); deleteOnExit() }
        val to = File.createTempFile("roz", ".out").apply { deleteOnExit() }
        val p = ProcessBuilder("node", script.path, arg).redirectErrorStream(true).redirectInput(from).redirectOutput(to).start()
        p.waitFor(60, TimeUnit.SECONDS)
        assertEquals(to.readText().take(3000), 0, p.exitValue())
        return to.readText()
    }

    @Test fun `agrees with the app`() {
        val cases = JSONArray(node("make"))
        val out = JSONArray()
        for (c in Rules.objects(cases)) {
            val s = c.getJSONObject("saved")
            val today = c.getString("today")
            if (c.getString("op") == "finish") Rules.finish(s, today, c.getLong("now"))
            Rules.sync(s, today)
            if (c.getString("op") == "tap") Rules.tap(s, today, c.getString("id"), c.getLong("now"))
            if (c.getString("op") == "start") Rules.start(s, today, c.getString("id"), c.getLong("now"))
            out.put(s)
        }
        println(node("check", out.toString()))
    }
}
