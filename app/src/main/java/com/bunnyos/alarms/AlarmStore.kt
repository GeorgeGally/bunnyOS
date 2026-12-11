package com.bunnyos.alarms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

internal class AlarmStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("bunnyos-alarms", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(AlarmManager::class.java)

    fun all(): List<Alarm> {
        val array = JSONArray(prefs.getString("alarms", "[]"))
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val days = item.getJSONArray("days")
            Alarm(item.getString("id"), item.getInt("hour"), item.getInt("minute"),
                AlarmSound.valueOf(item.getString("sound")),
                (0 until days.length()).map { DayOfWeek.of(days.getInt(it)) }.toSet(),
                item.getBoolean("enabled"), item.optLong("snoozedUntil"))
        }
    }

    fun find(id: String): Alarm? = all().firstOrNull { it.id == id }
    fun canSchedule(): Boolean = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    fun save(alarm: Alarm) {
        check(canSchedule() || !alarm.enabled && alarm.snoozedUntil == 0L) { "Allow alarms in Settings first." }
        write(all().filterNot { it.id == alarm.id } + alarm)
        schedule(alarm)
    }

    fun delete(id: String) {
        manager.cancel(operation(id))
        prefs.edit().remove("scheduled.$id").commit()
        write(all().filterNot { it.id == id })
        if (AlarmPlaybackService.ringing?.id == id) context.stopService(Intent(context, AlarmPlaybackService::class.java))
    }

    fun restore() {
        if (canSchedule()) all().forEach(::schedule)
    }

    fun consume(id: String, timestamp: Long): Alarm? {
        if (timestamp == 0L || prefs.getLong("scheduled.$id", 0) != timestamp) return null
        val alarm = find(id) ?: return null
        if (!alarm.enabled && alarm.snoozedUntil == 0L) return null
        prefs.edit().remove("scheduled.$id").commit()
        val next = alarm.copy(enabled = alarm.enabled && alarm.days.isNotEmpty(), snoozedUntil = 0)
        write(all().map { if (it.id == id) next else it })
        if (canSchedule()) schedule(next)
        return alarm
    }

    fun snooze(id: String) {
        val alarm = find(id) ?: return
        save(alarm.copy(snoozedUntil = System.currentTimeMillis() + SNOOZE_MILLIS))
    }

    private fun write(alarms: List<Alarm>) {
        val array = JSONArray()
        alarms.forEach { alarm ->
            array.put(JSONObject().put("id", alarm.id).put("hour", alarm.hour).put("minute", alarm.minute)
                .put("sound", alarm.sound.name).put("days", JSONArray(alarm.days.map { it.value }))
                .put("enabled", alarm.enabled).put("snoozedUntil", alarm.snoozedUntil))
        }
        check(prefs.edit().putString("alarms", array.toString()).commit()) { "Could not save this alarm." }
    }

    private fun schedule(alarm: Alarm) {
        val next = alarm.nextOccurrence(Instant.now(), ZoneId.systemDefault())
        if (next == null) {
            manager.cancel(operation(alarm.id))
            prefs.edit().remove("scheduled.${alarm.id}").commit()
            return
        }
        val at = next.toEpochMilli()
        val show = PendingIntent.getActivity(context, 0, Intent(context, AlarmsActivity::class.java), FLAGS)
        manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), operation(alarm.id, at))
        prefs.edit().putLong("scheduled.${alarm.id}", at).commit()
    }

    private fun operation(id: String, at: Long = 0): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, AlarmReceiver::class.java).setAction(FIRE)
            .setData(Uri.parse("bunnyos://alarms/$id")).putExtra("at", at), FLAGS)

    companion object {
        const val FIRE = "com.bunnyos.alarms.FIRE"
        const val SNOOZE_MILLIS = 5 * 60 * 1000L
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}
