package com.chiraglabs.meru.widget

import android.content.Context
import com.chiraglabs.meru.meru.DotState
import com.chiraglabs.meru.meru.MeruAction
import com.chiraglabs.meru.meru.MeruButton
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The day the widget last drew, kept so a tap can repaint the whole widget at
 * once (its scrolling list can't change one row alone) without reading the
 * database: in memory while the app runs, in a small file for a dead start.
 * Only ever a picture of the day: [DayWidget.refresh] puts the truth back.
 */
internal object WidgetDayStore {

    private const val FILE = "widget_day.json"
    private const val VERSION = 1

    @Volatile private var last: WidgetDay? = null
    @Volatile private var lastJson: String? = null

    private fun file(app: Context) = File(app.noBackupFilesDir, FILE)

    /** What was last drawn, or null when nothing has been (or the file can't be read). */
    fun read(app: Context): WidgetDay? = last ?: runCatching {
        val f = file(app)
        if (f.exists()) decode(f.readText())?.also { last = it } else null
    }.getOrNull()

    /** Keeps [d] as what is drawn now. Writes the file only when the day changed. */
    fun write(app: Context, d: WidgetDay) {
        last = d
        val json = encode(d)
        if (json == lastJson) return
        runCatching {
            val f = file(app)
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(f)) f.writeText(json)
            lastJson = json
        }
    }

    // ---- JSON ----

    fun encode(d: WidgetDay): String = JSONObject()
        .put("v", VERSION)
        .put("title", d.title)
        .put("stamp", d.stamp)
        .put("dots", JSONArray().apply { d.dots.forEach { put(JSONObject().put("s", it.state.name).put("t", it.task).put("k", it.key)) } })
        .put("now", d.now?.let { n ->
            JSONObject().put("key", n.key).put("label", n.label).put("isNow", n.isNow).put("name", n.name).put("sub", n.sub)
                .put("button", n.button?.let(::button) ?: JSONObject.NULL).put("buttonLabel", n.buttonLabel).put("kept", n.kept)
        } ?: JSONObject.NULL)
        .put("rows", JSONArray().apply {
            d.rows.forEach { r ->
                put(
                    JSONObject().put("key", r.key).put("time", r.time).put("name", r.name).put("sub", r.sub).put("overdue", r.overdue)
                        .put("mark", r.mark.name).put("button", r.button?.let(::button) ?: JSONObject.NULL)
                        .put("label", r.label).put("say", r.say).put("kept", r.kept),
                )
            }
        })
        .put("kept", d.kept).put("total", d.total).put("left", d.left)
        .put("evening", d.evening).put("dark", d.dark).put("doneWord", d.doneWord)
        .toString()

    fun decode(json: String): WidgetDay? = runCatching {
        val o = JSONObject(json)
        if (o.optInt("v") != VERSION) return null
        val dots = o.getJSONArray("dots").let { a ->
            List(a.length()) { i -> a.getJSONObject(i).let { WidgetDot(DotState.valueOf(it.getString("s")), it.getBoolean("t"), it.getString("k")) } }
        }
        val now = o.optJSONObject("now")?.let { n ->
            WidgetNow(
                key = n.getString("key"), label = n.getString("label"), isNow = n.getBoolean("isNow"), name = n.getString("name"),
                sub = n.getString("sub"), button = n.optJSONObject("button")?.let(::button), buttonLabel = n.getString("buttonLabel"),
                kept = n.getBoolean("kept"),
            )
        }
        val rows = o.getJSONArray("rows").let { a ->
            List(a.length()) { i ->
                a.getJSONObject(i).let { r ->
                    WidgetRow(
                        key = r.getString("key"), time = r.getString("time"), name = r.getString("name"), sub = r.getString("sub"),
                        overdue = r.getBoolean("overdue"), mark = WidgetMark.valueOf(r.getString("mark")),
                        button = r.optJSONObject("button")?.let(::button), label = r.getString("label"), say = r.getString("say"),
                        kept = r.getBoolean("kept"),
                    )
                }
            }
        }
        WidgetDay(
            title = o.getString("title"), stamp = o.getString("stamp"), dots = dots, now = now, rows = rows,
            kept = o.getInt("kept"), total = o.getInt("total"), left = o.getInt("left"), evening = o.getBoolean("evening"),
            dark = o.getBoolean("dark"), doneWord = o.getString("doneWord"),
        )
    }.getOrNull()

    private fun button(b: MeruButton): JSONObject = JSONObject()
        .put("label", b.label).put("action", b.action.name).put("key", b.key ?: JSONObject.NULL).put("amount", b.amount)
        .put("say", b.say ?: JSONObject.NULL)

    private fun button(o: JSONObject) = MeruButton(
        label = o.getString("label"),
        action = MeruAction.valueOf(o.getString("action")),
        key = if (o.isNull("key")) null else o.getString("key"),
        amount = o.getInt("amount"),
        say = if (o.isNull("say")) null else o.getString("say"),
    )
}
