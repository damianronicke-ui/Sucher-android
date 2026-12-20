package app.tagwerk

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** A recurring routine. days = bit mask, Monday = bit 0 … Sunday = bit 6. remind = minutes after midnight, -1 = none. */
class Routine(
    var id: String,
    var name: String,
    var cat: Int,
    var days: Int,
    var remind: Int,
    var note: String,
    var created: String
)

/** A one-off appointment or task. time = minutes after midnight or -1; before = reminder minutes before, -1 = none. */
class Entry(
    var id: String,
    var title: String,
    var date: String,
    var time: Int,
    var before: Int,
    var done: Boolean,
    var note: String
)

class Cat(val name: String, val color: Int)

val CATS = listOf(
    Cat("Gym", 0xFFFF8A3D.toInt()),
    Cat("Lernen", 0xFF5AA9FF.toInt()),
    Cat("Gesundheit", 0xFF3DDC84.toInt()),
    Cat("Haushalt", 0xFFB78CFF.toInt()),
    Cat("Sonstiges", 0xFFFFD60A.toInt())
)

fun catOf(i: Int): Cat = CATS.getOrElse(i) { CATS.last() }

/** All data of the app, kept in one JSON file in the app's private storage. */
object Store {
    val routines = ArrayList<Routine>()
    val entries = ArrayList<Entry>()
    private val done = HashMap<String, HashSet<String>>()
    private var loaded = false

    fun today(): String = LocalDate.now().toString()

    fun newId(prefix: String): String = prefix + UUID.randomUUID().toString().replace("-", "").take(10)

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val f = File(ctx.filesDir, "tagwerk.json")
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            val ra = o.optJSONArray("routines") ?: JSONArray()
            for (i in 0 until ra.length()) {
                val r = ra.getJSONObject(i)
                routines.add(
                    Routine(
                        r.getString("id"), r.optString("name"), r.optInt("cat", 0), r.optInt("days", 127),
                        r.optInt("remind", -1), r.optString("note"), r.optString("created", today())
                    )
                )
            }
            val ea = o.optJSONArray("entries") ?: JSONArray()
            for (i in 0 until ea.length()) {
                val e = ea.getJSONObject(i)
                entries.add(
                    Entry(
                        e.getString("id"), e.optString("title"), e.optString("date", today()), e.optInt("time", -1),
                        e.optInt("before", -1), e.optBoolean("done", false), e.optString("note")
                    )
                )
            }
            val d = o.optJSONObject("done") ?: JSONObject()
            val keys = d.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = d.optJSONArray(k) ?: continue
                val s = HashSet<String>()
                for (i in 0 until arr.length()) s.add(arr.getString(i))
                done[k] = s
            }
        } catch (e: Exception) {
            // a damaged file starts the app empty instead of crashing it
        }
    }

    @Synchronized
    fun save(ctx: Context) {
        val o = JSONObject()
        val ra = JSONArray()
        for (r in routines) {
            ra.put(
                JSONObject().put("id", r.id).put("name", r.name).put("cat", r.cat).put("days", r.days)
                    .put("remind", r.remind).put("note", r.note).put("created", r.created)
            )
        }
        val ea = JSONArray()
        for (e in entries) {
            ea.put(
                JSONObject().put("id", e.id).put("title", e.title).put("date", e.date).put("time", e.time)
                    .put("before", e.before).put("done", e.done).put("note", e.note)
            )
        }
        val ids = routines.map { it.id }.toHashSet()
        val d = JSONObject()
        for ((k, s) in done) {
            val keep = s.filter { it in ids }
            if (keep.isNotEmpty()) d.put(k, JSONArray(keep))
        }
        o.put("version", 1).put("routines", ra).put("entries", ea).put("done", d)
        val tmp = File(ctx.filesDir, "tagwerk.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(ctx.filesDir, "tagwerk.json"))
    }

    fun isDue(r: Routine, d: LocalDate): Boolean =
        ((r.days shr (d.dayOfWeek.value - 1)) and 1) == 1 && d.toString() >= r.created

    fun isDone(r: Routine, d: LocalDate): Boolean = done[d.toString()]?.contains(r.id) == true

    fun setDone(id: String, date: String, on: Boolean) {
        val s = done.getOrPut(date) { HashSet() }
        if (on) s.add(id) else s.remove(id)
    }

    /** How many scheduled days in a row the routine was done, up to today (today counts once it is done). */
    fun streak(r: Routine): Int {
        var d = LocalDate.now()
        if (!isDone(r, d)) d = d.minusDays(1)
        var n = 0
        var guard = 0
        while (guard < 1000) {
            guard++
            if (d.toString() < r.created) break
            if (isDue(r, d)) {
                if (isDone(r, d)) n++ else break
            }
            d = d.minusDays(1)
        }
        return n
    }

    /** Share of the day's routines that were done, or -1 when none was scheduled. */
    fun ratio(d: LocalDate): Float {
        val due = routines.filter { isDue(it, d) }
        if (due.isEmpty()) return -1f
        return due.count { isDone(it, d) }.toFloat() / due.size
    }
}
