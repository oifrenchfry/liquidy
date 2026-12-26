package io.github.janhurn9400.liquidy.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/** Today's time in apps for the Screen Time widget, from Android's usage events ("Usage access"). */
object ScreenTime {
    /** [top] with their packages in [apps]; [hours] is the time in each hour since midnight. */
    class Day(val total: Long, val top: List<Pair<String, Long>>, val apps: List<String> = emptyList(), val hours: LongArray = LongArray(24))

    /** Stands for "the screen went off or locked": nothing is in front after it. */
    const val NOTHING = ""

    /**
     * (package, time, resumed) in order → ms per package up to [now]. Only one app is in front at a time: Android does not
     * report every pause, and apps left open that way added up to more hours than the day had.
     */
    fun sum(events: List<Triple<String, Long, Boolean>>, now: Long, span: (String, Long, Long) -> Unit = { _, _, _ -> }): Map<String, Long> {
        val open = HashMap<String, Long>()
        val total = HashMap<String, Long>()
        for ((pkg, at, resumed) in events) {
            val closing = when {
                resumed -> open.keys.filter { it != pkg }
                pkg == NOTHING -> open.keys.toList()
                else -> listOf(pkg)
            }
            closing.forEach { p -> open.remove(p)?.let { total[p] = (total[p] ?: 0) + (at - it); span(p, it, at) } }
            if (resumed) open.putIfAbsent(pkg, at)
        }
        open.forEach { (pkg, since) -> total[pkg] = (total[pkg] ?: 0) + (now - since); span(pkg, since, now) }
        return total
    }

    fun granted(c: Context): Boolean = c.getSystemService(android.app.AppOpsManager::class.java)
        ?.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) ==
        android.app.AppOpsManager.MODE_ALLOWED

    /** null = no usage access. The launcher itself does not count. */
    fun today(c: Context, now: Long = System.currentTimeMillis()): Day? {
        val usm = c.getSystemService(UsageStatsManager::class.java) ?: return null
        if (!granted(c)) return null
        val start = Calendar.getInstance().apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val events = runCatching { usm.queryEvents(start, now) }.getOrNull() ?: return null
        val list = ArrayList<Triple<String, Long, Boolean>>()
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            val resumed = e.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            if (resumed || e.eventType == UsageEvents.Event.ACTIVITY_PAUSED) list += Triple(e.packageName, e.timeStamp, resumed)
            else if (e.eventType == UsageEvents.Event.SCREEN_NON_INTERACTIVE || e.eventType == UsageEvents.Event.KEYGUARD_SHOWN ||
                e.eventType == UsageEvents.Event.DEVICE_SHUTDOWN) list += Triple(NOTHING, e.timeStamp, false)
        }
        val hours = LongArray(24)
        val per = sum(list, now) { pkg, from, to -> if (pkg != c.packageName) addHours(hours, from - start, to - start) }
            .filterKeys { it != c.packageName }
        val pm = c.packageManager
        // hidden apps count in the total but are never named
        val named = per.entries.filter { AppLocks.of(c, it.key, android.os.Process.myUserHandle()) != AppLocks.State.Hidden }
        val top = named.sortedByDescending { it.value }.take(4)
        return Day(per.values.sum(), top.map { (pkg, ms) ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) to ms
        }, top.map { it.key }, hours)
    }

    /** Splits [from]..[to] (ms since midnight) over the hour slots; a 25-hour day's last hour counts into the last slot. */
    fun addHours(hours: LongArray, from: Long, to: Long) {
        var at = from.coerceAtLeast(0)
        while (at < to) {
            val slot = (at / 3_600_000L).toInt()
            val end = if (slot >= hours.lastIndex) to else minOf(to, (slot + 1) * 3_600_000L)
            hours[minOf(slot, hours.lastIndex)] += end - at
            at = end
        }
    }

    fun text(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }
}
