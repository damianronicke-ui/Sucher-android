package app.tagwerk

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** Schedules and shows the reminders. */
object Reminders {
    const val CHANNEL = "erinnerungen"
    const val ACTION_REMIND = "app.tagwerk.REMIND"
    const val ACTION_DONE = "app.tagwerk.DONE"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Erinnerungen", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "Erinnerungen an Routinen, Termine und Aufgaben"
            nm.createNotificationChannel(ch)
        }
    }

    private fun alarmIntent(ctx: Context, id: String): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java)
            .setAction(ACTION_REMIND)
            .setData(Uri.parse("tagwerk://remind/$id"))
            .putExtra("id", id)
        return PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun cancel(ctx: Context, id: String) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(ctx, id))
        NotificationManagerCompat.from(ctx).cancel(id.hashCode())
    }

    private fun nextRoutine(r: Routine, now: LocalDateTime): LocalDateTime? {
        if (r.remind < 0 || (r.days and 127) == 0) return null
        val t = LocalTime.of(r.remind / 60, r.remind % 60)
        val limit = now.plusSeconds(30)
        for (i in 0..8) {
            val d = now.toLocalDate().plusDays(i.toLong())
            val dt = LocalDateTime.of(d, t)
            if (dt.isAfter(limit) && Store.isDue(r, d) && !Store.isDone(r, d)) return dt
        }
        return null
    }

    private fun entryTime(e: Entry): LocalDateTime? {
        if (e.time < 0) return null
        val d = try {
            LocalDate.parse(e.date)
        } catch (x: Exception) {
            return null
        }
        return LocalDateTime.of(d, LocalTime.of(e.time / 60, e.time % 60))
    }

    private fun nextEntry(e: Entry, now: LocalDateTime): LocalDateTime? {
        if (e.done || e.before < 0) return null
        val t = entryTime(e)?.minusMinutes(e.before.toLong()) ?: return null
        return if (t.isAfter(now.plusSeconds(30))) t else null
    }

    /** Sets the next alarm for every routine and entry. Safe to call often. */
    fun scheduleAll(ctx: Context) {
        Store.load(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        for (r in Store.routines) {
            val t = nextRoutine(r, now)
            if (t == null) am.cancel(alarmIntent(ctx, r.id)) else set(ctx, am, r.id, t)
        }
        for (e in Store.entries) {
            val t = nextEntry(e, now)
            if (t == null) am.cancel(alarmIntent(ctx, e.id)) else set(ctx, am, e.id, t)
        }
    }

    private fun set(ctx: Context, am: AlarmManager, id: String, t: LocalDateTime) {
        val ms = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val p = alarmIntent(ctx, id)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
        }
    }

    private fun hm(m: Int): String = String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)

    fun show(ctx: Context, id: String) {
        Store.load(ctx)
        ensureChannel(ctx)
        val today = LocalDate.now()
        val r = Store.routines.firstOrNull { it.id == id }
        val e = Store.entries.firstOrNull { it.id == id }
        val title: String
        val text: String
        var color = 0xFF3DDC84.toInt()
        if (r != null) {
            if (Store.isDone(r, today) || !Store.isDue(r, today)) return
            title = r.name
            val s = Store.streak(r)
            text = when {
                s >= 2 -> "Halte deine Serie: $s Tage in Folge."
                r.note.isNotBlank() -> r.note
                else -> "Zeit für ${r.name}."
            }
            color = catOf(r.cat).color
        } else if (e != null) {
            if (e.done) return
            title = e.title
            val d = try { LocalDate.parse(e.date) } catch (x: Exception) { today }
            val day = when (d) {
                today -> "Heute"
                today.plusDays(1) -> "Morgen"
                else -> "Am " + d.dayOfMonth + "." + d.monthValue + "."
            }
            text = (if (e.time >= 0) "$day um ${hm(e.time)}" else day) + (if (e.note.isNotBlank()) " – ${e.note}" else "")
            color = 0xFFFFD60A.toInt()
        } else {
            return
        }
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val doneIntent = Intent(ctx, ReminderReceiver::class.java)
            .setAction(ACTION_DONE)
            .setData(Uri.parse("tagwerk://done/$id"))
            .putExtra("id", id)
            .putExtra("date", today.toString())
        val donePi = PendingIntent.getBroadcast(ctx, 0, doneIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(color)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(R.drawable.ic_check, "Erledigt", donePi)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id.hashCode(), n)
        } catch (x: SecurityException) {
            // notifications are switched off
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id")
        when (intent.action) {
            Reminders.ACTION_REMIND -> {
                if (id != null) Reminders.show(context, id)
                Reminders.scheduleAll(context)
            }
            Reminders.ACTION_DONE -> if (id != null) {
                Store.load(context)
                val date = intent.getStringExtra("date") ?: Store.today()
                if (Store.routines.any { it.id == id }) {
                    Store.setDone(id, date, true)
                } else {
                    Store.entries.firstOrNull { it.id == id }?.done = true
                }
                Store.save(context)
                NotificationManagerCompat.from(context).cancel(id.hashCode())
                Reminders.scheduleAll(context)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.scheduleAll(context)
    }
}
