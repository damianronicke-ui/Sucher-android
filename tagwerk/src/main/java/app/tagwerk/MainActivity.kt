package app.tagwerk

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val bg = 0xFF0E0F12.toInt()
    private val card = 0xFF1A1C21.toInt()
    private val card2 = 0xFF262930.toInt()
    private val ink = 0xFFF3F4F6.toInt()
    private val mut = 0xFF8B8F98.toInt()
    private val accent = 0xFF3DDC84.toInt()
    private val entryColor = 0xFFFFD60A.toInt()
    private val dlgTheme = android.R.style.Theme_Material_Dialog_Alert
    private val dayNames = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
    private val fmtLong = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)
    private val fmtMonth = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMAN)

    private class Tpl(val name: String, val cat: Int, val days: Int, val remind: Int)

    private val templates = listOf(
        Tpl("Gym", 0, 21, 18 * 60),
        Tpl("Lernen", 1, 127, 19 * 60),
        Tpl("Wasser trinken", 2, 127, 10 * 60),
        Tpl("Lesen", 1, 127, 21 * 60 + 30),
        Tpl("Aufräumen", 3, 32, 10 * 60)
    )

    private lateinit var subTitle: TextView
    private val pages = ArrayList<ScrollView>()
    private val bodies = ArrayList<LinearLayout>()
    private val navItems = ArrayList<LinearLayout>()
    private lateinit var monthView: MonthView
    private var tab = 0
    private var calMonth: YearMonth = YearMonth.now()
    private var selDate: LocalDate = LocalDate.now()

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    // ------------------------------------------------------------------ setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.load(this)
        Reminders.ensureChannel(this)

        val root = FrameLayout(this)
        root.setBackgroundColor(bg)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(22), dp(18), dp(22), dp(8))
        head.addView(text("Tagwerk", 28f, ink, true))
        subTitle = text("", 14f, mut)
        head.addView(subTitle)
        col.addView(head)

        val content = FrameLayout(this)
        for (i in 0 until 3) {
            val body = LinearLayout(this)
            body.orientation = LinearLayout.VERTICAL
            body.setPadding(dp(16), dp(6), dp(16), dp(110))
            val sv = ScrollView(this)
            sv.isFillViewport = true
            sv.addView(body)
            sv.visibility = if (i == 0) View.VISIBLE else View.GONE
            pages.add(sv)
            bodies.add(body)
            content.addView(sv, FrameLayout.LayoutParams(-1, -1))
        }
        col.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setBackgroundColor(0xFF15171B.toInt())
        nav.setPadding(0, dp(6), 0, dp(6))
        val labels = listOf("Heute", "Kalender", "Routinen")
        val icons = intArrayOf(R.drawable.ic_today, R.drawable.ic_calendar, R.drawable.ic_list)
        for (i in labels.indices) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val iv = ImageView(this)
            iv.setImageResource(icons[i])
            val tv = text(labels[i], 12f, mut, true)
            tv.gravity = Gravity.CENTER
            item.addView(iv, LinearLayout.LayoutParams(dp(24), dp(24)))
            item.addView(tv)
            item.setOnClickListener { showTab(i) }
            navItems.add(item)
            nav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        col.addView(nav, LinearLayout.LayoutParams(-1, dp(64)))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val fab = ImageView(this)
        fab.setImageResource(R.drawable.ic_plus)
        fab.imageTintList = ColorStateList.valueOf(bg)
        fab.background = oval(accent)
        fab.scaleType = ImageView.ScaleType.CENTER
        fab.elevation = dp(6).toFloat()
        fab.contentDescription = "Neu anlegen"
        fab.setOnClickListener { onFab() }
        root.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(20)
            bottomMargin = dp(82)
        })
        setContentView(root)

        monthView = MonthView(this)
        monthView.onSelect = { d ->
            selDate = d
            calMonth = YearMonth.from(d)
            render()
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Reminders.scheduleAll(this)
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    // ------------------------------------------------------------------ helpers

    private fun dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun round(color: Int, r: Number): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        return g
    }

    private fun oval(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun ring(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.TRANSPARENT)
        g.setStroke(dp(2), color)
        return g
    }

    private fun pill(s: String, bgColor: Int = card2, fg: Int = ink): TextView {
        val t = text(s, 13.5f, fg, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(14), 0, dp(14), 0)
        t.background = round(bgColor, 100)
        t.isSingleLine = true
        return t
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun hm(m: Int): String = String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)

    private fun daysText(d: Int): String = when (d and 127) {
        127 -> "Täglich"
        31 -> "Werktags"
        96 -> "Wochenende"
        else -> dayNames.filterIndexed { i, _ -> ((d shr i) and 1) == 1 }.joinToString(", ")
    }

    private fun dayTitle(d: LocalDate): String {
        val t = LocalDate.now()
        return when (d) {
            t -> "Heute, " + d.dayOfMonth + ". " + d.format(DateTimeFormatter.ofPattern("MMMM", Locale.GERMAN))
            t.plusDays(1) -> "Morgen, " + d.dayOfMonth + ". " + d.format(DateTimeFormatter.ofPattern("MMMM", Locale.GERMAN))
            else -> d.format(fmtLong)
        }
    }

    private fun shortDate(d: LocalDate): String = dayNames[d.dayOfWeek.value - 1] + ", " + d.dayOfMonth + "." + d.monthValue + "."

    private fun beforeText(b: Int): String = when (b) {
        0 -> "Erinnerung zur Uhrzeit"
        15 -> "Erinnerung 15 Min vorher"
        60 -> "Erinnerung 1 Std vorher"
        1440 -> "Erinnerung 1 Tag vorher"
        else -> ""
    }

    private fun section(s: String): TextView {
        val t = text(s, 13f, mut, true)
        t.setPadding(dp(4), dp(18), 0, dp(8))
        return t
    }

    private fun hint(s: String): TextView {
        val t = text(s, 14f, mut)
        t.setPadding(dp(4), dp(6), dp(4), dp(6))
        return t
    }

    private fun label(s: String): TextView {
        val t = text(s, 13f, mut, true)
        t.setPadding(0, dp(16), 0, dp(8))
        return t
    }

    private fun notificationsOn(): Boolean = NotificationManagerCompat.from(this).areNotificationsEnabled()

    private fun changed() {
        Store.save(this)
        Reminders.scheduleAll(this)
        render()
    }

    // ------------------------------------------------------------------ navigation

    private fun showTab(i: Int) {
        tab = i
        pages.forEachIndexed { j, p -> p.visibility = if (j == i) View.VISIBLE else View.GONE }
        navItems.forEachIndexed { j, item ->
            val c = if (j == i) accent else mut
            (item.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(c)
            (item.getChildAt(1) as TextView).setTextColor(c)
        }
        render()
    }

    private fun render() {
        if (pages.isEmpty()) return
        subTitle.text = LocalDate.now().format(fmtLong)
        when (tab) {
            0 -> renderToday()
            1 -> renderCalendar()
            else -> renderRoutines()
        }
    }

    private fun onFab() {
        if (tab == 2) {
            editRoutine(null)
            return
        }
        val date = if (tab == 1) selDate else LocalDate.now()
        AlertDialog.Builder(this, dlgTheme)
            .setTitle("Neu anlegen")
            .setItems(arrayOf("Routine – wiederkehrend, z. B. Gym", "Termin oder Aufgabe – einmalig")) { _, which ->
                if (which == 0) editRoutine(null) else editEntry(null, date)
            }
            .show()
    }

    // ------------------------------------------------------------------ rows and cards

    private fun row(color: Int, title: String, sub: String, done: Boolean?, onCheck: (() -> Unit)?, onClick: () -> Unit): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.background = round(card, 18)
        r.setPadding(dp(14), dp(12), dp(10), dp(12))
        r.setOnClickListener { onClick() }
        val bar = View(this)
        bar.background = round(color, 3)
        r.addView(bar, LinearLayout.LayoutParams(dp(5), dp(38)).apply { marginEnd = dp(14) })
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val t = text(title, 16f, if (done == true) mut else ink, true)
        if (done == true) t.paintFlags = t.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        texts.addView(t)
        if (sub.isNotEmpty()) texts.addView(text(sub, 13f, mut))
        r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (done != null) {
            val chk = ImageView(this)
            chk.scaleType = ImageView.ScaleType.CENTER
            if (done) {
                chk.setImageResource(R.drawable.ic_check)
                chk.imageTintList = ColorStateList.valueOf(bg)
                chk.background = oval(color)
                chk.contentDescription = "Erledigt – antippen zum Zurücknehmen"
            } else {
                chk.background = ring(color)
                chk.contentDescription = "Als erledigt markieren"
            }
            if (onCheck != null) chk.setOnClickListener { onCheck() } else chk.alpha = 0.35f
            r.addView(chk, LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        r.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        return r
    }

    private fun routineRow(r: Routine, date: LocalDate, withCheck: Boolean = true): View {
        val done = Store.isDone(r, date)
        val sub = StringBuilder()
        if (withCheck) sub.append(catOf(r.cat).name) else sub.append(daysText(r.days))
        if (r.remind >= 0) sub.append(" · ").append(hm(r.remind))
        val s = Store.streak(r)
        if (s >= 2) sub.append(" · ").append(s).append(" Tage in Folge")
        val toggle: (() -> Unit)? = if (withCheck && !date.isAfter(LocalDate.now())) {
            {
                Store.setDone(r.id, date.toString(), !done)
                changed()
            }
        } else {
            null
        }
        return row(catOf(r.cat).color, r.name, sub.toString(), if (withCheck) done else null, toggle) { editRoutine(r) }
    }

    private fun entryRow(e: Entry, showDate: Boolean = false): View {
        val parts = ArrayList<String>()
        if (showDate) {
            try {
                parts.add(shortDate(LocalDate.parse(e.date)))
            } catch (x: Exception) {
                parts.add(e.date)
            }
        }
        parts.add(if (e.time >= 0) hm(e.time) else "Ganztägig")
        if (e.time >= 0 && e.before >= 0) parts.add(beforeText(e.before))
        return row(entryColor, e.title, parts.joinToString(" · "), e.done, {
            e.done = !e.done
            changed()
        }) { editEntry(e, LocalDate.now()) }
    }

    private fun cardBox(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = round(card, 20)
        c.setPadding(dp(18), dp(16), dp(18), dp(16))
        c.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        return c
    }

    private fun progressCard(doneN: Int, total: Int, eDone: Int, eTotal: Int): View {
        val c = cardBox()
        if (total == 0) {
            c.addView(text("Heute keine Routinen", 20f, ink, true))
        } else {
            c.addView(text("$doneN von $total", 30f, if (doneN == total) accent else ink, true))
        }
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.background = round(card2, 100)
        val frac = if (total == 0) 0f else doneN.toFloat() / total
        if (frac > 0f) {
            val fill = View(this)
            fill.background = round(accent, 100)
            bar.addView(fill, LinearLayout.LayoutParams(0, -1, frac))
        }
        if (frac < 1f) bar.addView(View(this), LinearLayout.LayoutParams(0, -1, 1f - frac))
        c.addView(bar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(10); bottomMargin = dp(10) })
        var sub = if (total == 0) "Füge Routinen hinzu oder plane einen Termin." else if (doneN == total) "Alles erledigt – stark!" else "Routinen erledigt"
        if (eTotal > 0) sub += " · $eDone von $eTotal Terminen"
        c.addView(text(sub, 14f, mut))
        return c
    }

    private fun noticeCard(): View {
        val c = cardBox()
        c.addView(text("Benachrichtigungen sind aus", 16f, ink, true))
        val t = text("Ohne sie kommen keine Erinnerungen an.", 14f, mut)
        t.setPadding(0, dp(4), 0, dp(10))
        c.addView(t)
        val b = pill("Einschalten", accent, bg)
        b.setOnClickListener {
            val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            try {
                startActivity(i)
            } catch (x: ActivityNotFoundException) {
                toast("Bitte in den Einstellungen einschalten")
            }
        }
        c.addView(b, LinearLayout.LayoutParams(-2, dp(38)))
        return c
    }

    private fun templatesCard(first: Boolean): View? {
        val free = templates.filter { t -> Store.routines.none { it.name.equals(t.name, ignoreCase = true) } }
        if (free.isEmpty()) return null
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.addView(section(if (first) "Leg los mit einer Vorlage" else "Vorlagen"))
        if (first) c.addView(hint("Antippen fügt sie hinzu. Alles lässt sich später ändern."))
        for (t in free) {
            c.addView(row(catOf(t.cat).color, "+ " + t.name, daysText(t.days) + " · " + hm(t.remind), null, null) {
                Store.routines.add(Routine(Store.newId("r_"), t.name, t.cat, t.days, t.remind, "", Store.today()))
                changed()
                toast("„${t.name}“ hinzugefügt")
            })
        }
        return c
    }

    // ------------------------------------------------------------------ screens

    private fun renderToday() {
        val b = bodies[0]
        b.removeAllViews()
        val today = LocalDate.now()
        if (!notificationsOn()) b.addView(noticeCard())
        val due = Store.routines.filter { Store.isDue(it, today) }
            .sortedWith(compareBy<Routine>({ if (it.remind < 0) 100000 else it.remind }, { it.name }))
        val doneN = due.count { Store.isDone(it, today) }
        val ents = Store.entries.filter { it.date == today.toString() }.sortedBy { it.time }
        b.addView(progressCard(doneN, due.size, ents.count { it.done }, ents.size))
        if (Store.routines.isEmpty() && Store.entries.isEmpty()) {
            templatesCard(true)?.let { b.addView(it) }
            return
        }
        if (due.isNotEmpty()) {
            b.addView(section("Routinen"))
            for (r in due) b.addView(routineRow(r, today))
        }
        if (ents.isNotEmpty()) {
            b.addView(section("Termine & Aufgaben"))
            for (e in ents) b.addView(entryRow(e))
        }
        val soon = Store.entries.filter {
            val d = try {
                LocalDate.parse(it.date)
            } catch (x: Exception) {
                null
            }
            d != null && d.isAfter(today) && !d.isAfter(today.plusDays(7)) && !it.done
        }.sortedWith(compareBy<Entry>({ it.date }, { it.time })).take(6)
        if (soon.isNotEmpty()) {
            b.addView(section("Nächste 7 Tage"))
            for (e in soon) b.addView(entryRow(e, true))
        }
        val undone = Store.entries.filter {
            !it.done && it.date < today.toString() && it.date >= today.minusDays(14).toString()
        }.sortedBy { it.date }
        if (undone.isNotEmpty()) {
            b.addView(section("Noch offen"))
            for (e in undone) b.addView(entryRow(e, true))
        }
    }

    private fun renderCalendar() {
        val b = bodies[1]
        b.removeAllViews()
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val prev = ImageView(this)
        prev.setImageResource(R.drawable.ic_left)
        prev.imageTintList = ColorStateList.valueOf(ink)
        prev.scaleType = ImageView.ScaleType.CENTER
        prev.contentDescription = "Vorheriger Monat"
        prev.setOnClickListener {
            calMonth = calMonth.minusMonths(1)
            render()
        }
        val next = ImageView(this)
        next.setImageResource(R.drawable.ic_right)
        next.imageTintList = ColorStateList.valueOf(ink)
        next.scaleType = ImageView.ScaleType.CENTER
        next.contentDescription = "Nächster Monat"
        next.setOnClickListener {
            calMonth = calMonth.plusMonths(1)
            render()
        }
        val title = text(calMonth.format(fmtMonth), 18f, ink, true)
        title.gravity = Gravity.CENTER
        title.setOnClickListener {
            calMonth = YearMonth.now()
            selDate = LocalDate.now()
            render()
        }
        head.addView(prev, LinearLayout.LayoutParams(dp(44), dp(44)))
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(next, LinearLayout.LayoutParams(dp(44), dp(44)))
        b.addView(head)

        (monthView.parent as? ViewGroup)?.removeView(monthView)
        monthView.month = calMonth
        monthView.selected = selDate
        monthView.ratio = { d -> Store.ratio(d) }
        monthView.hasEntries = { d -> Store.entries.any { it.date == d.toString() } }
        val cardWrap = cardBox()
        cardWrap.setPadding(dp(8), dp(10), dp(8), dp(6))
        cardWrap.addView(monthView, LinearLayout.LayoutParams(-1, -2))
        val legend = text("Ring = erledigte Routinen  ·  Punkt = Termin", 12f, mut)
        legend.gravity = Gravity.CENTER
        legend.setPadding(0, dp(4), 0, dp(4))
        cardWrap.addView(legend)
        b.addView(cardWrap)
        monthView.requestLayout()
        monthView.invalidate()

        b.addView(section(dayTitle(selDate)))
        val due = Store.routines.filter { Store.isDue(it, selDate) }
            .sortedWith(compareBy<Routine>({ if (it.remind < 0) 100000 else it.remind }, { it.name }))
        val ents = Store.entries.filter { it.date == selDate.toString() }.sortedBy { it.time }
        if (due.isEmpty() && ents.isEmpty()) b.addView(hint("Nichts geplant."))
        for (r in due) b.addView(routineRow(r, selDate))
        for (e in ents) b.addView(entryRow(e))
        val add = pill("+  Termin am " + shortDate(selDate))
        add.setOnClickListener { editEntry(null, selDate) }
        b.addView(add, LinearLayout.LayoutParams(-2, dp(40)).apply { topMargin = dp(6) })
    }

    private fun renderRoutines() {
        val b = bodies[2]
        b.removeAllViews()
        if (Store.routines.isEmpty()) {
            b.addView(hint("Noch keine Routinen. Tippe auf + oder nimm eine Vorlage."))
        } else {
            b.addView(hint("Antippen zum Bearbeiten."))
            for (r in Store.routines.sortedBy { it.name.lowercase() }) b.addView(routineRow(r, LocalDate.now(), false))
        }
        templatesCard(Store.routines.isEmpty())?.let { b.addView(it) }
    }

    // ------------------------------------------------------------------ dialogs

    private fun confirmDelete(name: String, action: () -> Unit) {
        AlertDialog.Builder(this, dlgTheme)
            .setTitle("„$name“ löschen?")
            .setMessage("Das lässt sich nicht rückgängig machen.")
            .setPositiveButton("Löschen") { _, _ -> action() }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun editRoutine(r0: Routine?) {
        var cat = r0?.cat ?: 0
        var days = r0?.days ?: 127
        val rem0 = r0?.remind ?: -1
        var remindOn = rem0 >= 0 || r0 == null
        var remind = if (rem0 >= 0) rem0 else 18 * 60

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(8), dp(22), dp(4))
        val name = EditText(this)
        name.hint = "Name, z. B. Gym oder Vokabeln"
        name.setText(r0?.name ?: "")
        name.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        name.isSingleLine = true
        box.addView(name)

        val catViews = ArrayList<TextView>()
        val dayViews = ArrayList<TextView>()
        fun refreshDays() {
            dayViews.forEachIndexed { i, v ->
                val on = ((days shr i) and 1) == 1
                v.background = round(if (on) catOf(cat).color else card2, 100)
                v.setTextColor(if (on) bg else ink)
            }
        }
        fun refreshCats() {
            catViews.forEachIndexed { i, v ->
                v.background = round(if (i == cat) catOf(i).color else card2, 100)
                v.setTextColor(if (i == cat) bg else ink)
            }
            refreshDays()
        }

        box.addView(label("Kategorie"))
        val catRow = LinearLayout(this)
        catRow.orientation = LinearLayout.HORIZONTAL
        CATS.forEachIndexed { i, c ->
            val v = pill(c.name)
            v.setOnClickListener {
                cat = i
                refreshCats()
            }
            catViews.add(v)
            catRow.addView(v, LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6) })
        }
        val catScroll = HorizontalScrollView(this)
        catScroll.isHorizontalScrollBarEnabled = false
        catScroll.addView(catRow)
        box.addView(catScroll)

        box.addView(label("Tage"))
        val dayRow = LinearLayout(this)
        dayRow.orientation = LinearLayout.HORIZONTAL
        dayNames.forEachIndexed { i, s ->
            val v = text(s, 13f, ink, true)
            v.gravity = Gravity.CENTER
            v.setOnClickListener {
                days = days xor (1 shl i)
                refreshDays()
            }
            dayViews.add(v)
            dayRow.addView(v, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(4) })
        }
        box.addView(dayRow)
        val quick = LinearLayout(this)
        quick.orientation = LinearLayout.HORIZONTAL
        for ((lab, mask) in listOf("Täglich" to 127, "Werktags" to 31, "Wochenende" to 96)) {
            val q = pill(lab, card, mut)
            q.setOnClickListener {
                days = mask
                refreshDays()
            }
            quick.addView(q, LinearLayout.LayoutParams(-2, dp(32)).apply { marginEnd = dp(6); topMargin = dp(8) })
        }
        box.addView(quick)
        refreshCats()

        box.addView(label("Erinnerung"))
        val remRow = LinearLayout(this)
        remRow.orientation = LinearLayout.HORIZONTAL
        remRow.gravity = Gravity.CENTER_VERTICAL
        val sw = Switch(this)
        sw.text = "Erinnern um"
        sw.textSize = 15f
        sw.setTextColor(ink)
        sw.isChecked = remindOn
        val timeBtn = pill(hm(remind))
        fun refreshRem() {
            timeBtn.text = hm(remind)
            timeBtn.alpha = if (remindOn) 1f else 0.35f
        }
        sw.setOnCheckedChangeListener { _, c ->
            remindOn = c
            refreshRem()
        }
        timeBtn.setOnClickListener {
            TimePickerDialog(this, dlgTheme, { _, h, m ->
                remind = h * 60 + m
                remindOn = true
                sw.isChecked = true
                refreshRem()
            }, remind / 60, remind % 60, true).show()
        }
        remRow.addView(sw, LinearLayout.LayoutParams(0, -2, 1f))
        remRow.addView(timeBtn, LinearLayout.LayoutParams(-2, dp(38)).apply { marginStart = dp(10) })
        box.addView(remRow)
        refreshRem()

        box.addView(label("Notiz"))
        val note = EditText(this)
        note.hint = "Optional, z. B. Beine und Rücken"
        note.setText(r0?.note ?: "")
        note.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        box.addView(note)

        val scroll = ScrollView(this)
        scroll.addView(box)
        val builder = AlertDialog.Builder(this, dlgTheme)
            .setTitle(if (r0 == null) "Neue Routine" else "Routine bearbeiten")
            .setView(scroll)
            .setPositiveButton("Speichern", null)
            .setNegativeButton("Abbrechen", null)
        if (r0 != null) {
            builder.setNeutralButton("Löschen") { _, _ ->
                confirmDelete(r0.name) {
                    Store.routines.remove(r0)
                    Reminders.cancel(this, r0.id)
                    changed()
                }
            }
        }
        val dlg = builder.create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isEmpty()) {
                    name.error = "Bitte einen Namen eingeben"
                    return@setOnClickListener
                }
                if ((days and 127) == 0) {
                    toast("Wähle mindestens einen Tag")
                    return@setOnClickListener
                }
                val r = r0 ?: Routine(Store.newId("r_"), n, cat, days, -1, "", Store.today()).also { Store.routines.add(it) }
                r.name = n
                r.cat = cat
                r.days = days
                r.remind = if (remindOn) remind else -1
                r.note = note.text.toString().trim()
                changed()
                dlg.dismiss()
                if (r0 == null) toast(if (remindOn) "Gespeichert – Erinnerung um ${hm(remind)}" else "Gespeichert")
            }
        }
        dlg.show()
    }

    private fun editEntry(e0: Entry?, date0: LocalDate) {
        var date = e0?.let {
            try {
                LocalDate.parse(it.date)
            } catch (x: Exception) {
                null
            }
        } ?: date0
        val t0 = e0?.time ?: -1
        var timeOn = t0 >= 0 || e0 == null
        var time = if (t0 >= 0) t0 else 18 * 60
        var before = if (e0 == null) 15 else e0.before

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(8), dp(22), dp(4))
        val title = EditText(this)
        title.hint = "Titel, z. B. Prüfung oder Arzttermin"
        title.setText(e0?.title ?: "")
        title.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        title.isSingleLine = true
        box.addView(title)

        box.addView(label("Wann"))
        val dateBtn = pill(shortDate(date))
        val timeRow = LinearLayout(this)
        timeRow.orientation = LinearLayout.HORIZONTAL
        timeRow.gravity = Gravity.CENTER_VERTICAL
        val sw = Switch(this)
        sw.text = "Uhrzeit"
        sw.textSize = 15f
        sw.setTextColor(ink)
        sw.isChecked = timeOn
        val timeBtn = pill(hm(time))
        val remViews = ArrayList<Pair<Int, TextView>>()
        val remLabel = label("Erinnerung")
        val remScroll = HorizontalScrollView(this)
        fun refresh() {
            dateBtn.text = shortDate(date)
            timeBtn.text = hm(time)
            timeBtn.alpha = if (timeOn) 1f else 0.35f
            for ((v, tv) in remViews) {
                val on = v == before
                tv.background = round(if (on) entryColor else card2, 100)
                tv.setTextColor(if (on) bg else ink)
            }
            remLabel.visibility = if (timeOn) View.VISIBLE else View.GONE
            remScroll.visibility = if (timeOn) View.VISIBLE else View.GONE
        }
        dateBtn.setOnClickListener {
            DatePickerDialog(this, dlgTheme, { _, y, m, d ->
                date = LocalDate.of(y, m + 1, d)
                refresh()
            }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        }
        sw.setOnCheckedChangeListener { _, c ->
            timeOn = c
            refresh()
        }
        timeBtn.setOnClickListener {
            TimePickerDialog(this, dlgTheme, { _, h, m ->
                time = h * 60 + m
                timeOn = true
                sw.isChecked = true
                refresh()
            }, time / 60, time % 60, true).show()
        }
        box.addView(dateBtn, LinearLayout.LayoutParams(-2, dp(38)))
        timeRow.addView(sw, LinearLayout.LayoutParams(0, -2, 1f))
        timeRow.addView(timeBtn, LinearLayout.LayoutParams(-2, dp(38)).apply { marginStart = dp(10) })
        box.addView(timeRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        box.addView(remLabel)
        val remRow = LinearLayout(this)
        remRow.orientation = LinearLayout.HORIZONTAL
        for ((v, s) in listOf(-1 to "Keine", 0 to "Zur Uhrzeit", 15 to "15 Min vorher", 60 to "1 Std vorher", 1440 to "1 Tag vorher")) {
            val tv = pill(s)
            tv.setOnClickListener {
                before = v
                refresh()
            }
            remViews.add(v to tv)
            remRow.addView(tv, LinearLayout.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6) })
        }
        remScroll.isHorizontalScrollBarEnabled = false
        remScroll.addView(remRow)
        box.addView(remScroll)

        box.addView(label("Notiz"))
        val note = EditText(this)
        note.hint = "Optional"
        note.setText(e0?.note ?: "")
        note.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        box.addView(note)

        val toCal = text("In Kalender-App übernehmen", 14f, accent, true)
        toCal.setPadding(0, dp(16), 0, dp(6))
        toCal.setOnClickListener { exportToCalendar(title.text.toString(), date, timeOn, time) }
        box.addView(toCal)
        refresh()

        val scroll = ScrollView(this)
        scroll.addView(box)
        val builder = AlertDialog.Builder(this, dlgTheme)
            .setTitle(if (e0 == null) "Neuer Termin" else "Termin bearbeiten")
            .setView(scroll)
            .setPositiveButton("Speichern", null)
            .setNegativeButton("Abbrechen", null)
        if (e0 != null) {
            builder.setNeutralButton("Löschen") { _, _ ->
                confirmDelete(e0.title) {
                    Store.entries.remove(e0)
                    Reminders.cancel(this, e0.id)
                    changed()
                }
            }
        }
        val dlg = builder.create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = title.text.toString().trim()
                if (n.isEmpty()) {
                    title.error = "Bitte einen Titel eingeben"
                    return@setOnClickListener
                }
                val e = e0 ?: Entry(Store.newId("e_"), n, date.toString(), -1, -1, false, "").also { Store.entries.add(it) }
                e.title = n
                e.date = date.toString()
                e.time = if (timeOn) time else -1
                e.before = if (timeOn) before else -1
                e.note = note.text.toString().trim()
                changed()
                dlg.dismiss()
            }
        }
        dlg.show()
    }

    private fun exportToCalendar(title: String, date: LocalDate, timeOn: Boolean, time: Int) {
        val start = if (timeOn) date.atTime(time / 60, time % 60) else date.atStartOfDay()
        val ms = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val i = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Termin" })
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + if (timeOn) 3_600_000L else 86_400_000L)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, !timeOn)
        try {
            startActivity(i)
        } catch (x: ActivityNotFoundException) {
            toast("Keine Kalender-App gefunden")
        }
    }
}
