package io.github.janhurn9400.liquidy.data

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.Executors

/**
 * Liquidy's own app switcher (Settings › Home Screen, off by default).
 *
 * Android shows a launcher no other app's tasks or pictures. So Liquidy keeps its own list: its accessibility service
 * reports which app comes to the front, and takes a picture of the screen shortly after. Not as the app is left: by
 * then the screen shows something else, and a picture of one window needs the right to read screen content, which
 * the service does not ask for.
 *
 * Android keeps the swipe up and pause from the bottom edge. When it opens Android's switcher, the service brings up
 * Liquidy's instead ([replaceSystem]), which also works from inside an app.
 * Usage access, if it is on, fills the list after a restart. Both list and pictures live in memory only. Tapping a card
 * starts the app again; swiping it away only takes the card out, as no launcher may quit another app.
 *
 * With Shizuku (optional) the calls further below run with the shell user's rights instead: Android's real task list
 * and pictures, and swiping a card away quits the app.
 */
object AppSwitcher {
    /** One card. [id] is Android's task id with Shizuku, else a number of our own. */
    data class Task(val id: Int, val component: ComponentName, val user: UserHandle)

    private const val PREFS = "app_switcher"
    private const val MAX = 16
    private const val MAX_PICTURES = 8
    /** Time for an app to draw its first screen, past its opening animation and splash. Not an animation value. */
    private const val PICTURE_DELAY = 900L
    /** The class of Android's switcher (Launcher3's quickstep, also in the Pixel Launcher). */
    private const val SYSTEM_SWITCHER = ".RecentsActivity"
    const val EXTRA_OPEN = "open_switcher"
    private const val USAGE_WINDOW = 24 * 60 * 60 * 1000L

    var enabled by mutableStateOf(false)
        private set
    var open by mutableStateOf(false)
        private set
    /** Android's switcher gesture opens Liquidy's. On with the feature unless turned off. */
    var replaceSystem by mutableStateOf(true)
        private set
    /** null = still loading; newest first. */
    var tasks by mutableStateOf<List<Task>?>(null)
        private set
    val pictures = mutableStateMapOf<Int, ImageBitmap>()
    private val closing = mutableStateListOf<Int>()

    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "AppSwitcher").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    /** Raised on every open and close, so pictures arriving late are dropped. */
    @Volatile private var generation = 0

    fun load(c: Context) {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("on", false)
        replaceSystem = prefs.getBoolean("replace", true)
    }

    fun setReplace(c: Context, on: Boolean) {
        replaceSystem = on
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("replace", on).apply()
    }

    fun set(c: Context, on: Boolean) {
        enabled = on
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
        if (!on) { close(); forget() }
    }

    // ── Our own list, without Shizuku ───────────────────────────────────────────────────

    private class Seen(val task: Task, var picture: Bitmap? = null)

    private data class Key(val pkg: String, val user: UserHandle)

    /** Newest last. Only touched on the main thread. */
    private val seen = LinkedHashMap<Key, Seen>()
    /** Cards swiped away, with the time, so that usage access does not bring them back. */
    private val dismissed = HashMap<Key, Long>()
    private var nextId = 1
    /** The app in front, to take its picture. */
    private var front: Key? = null
    private val PICTURE = Any()
    /** Whether [tasks] is Android's list (Shizuku) or ours. */
    private var real = false

    internal fun forget() { seen.clear(); dismissed.clear(); front = null }

    /**
     * A window came to the front (from the accessibility service). Only activities count: keyboards, dialogs and
     * Liquidy's own overlays are no apps.
     */
    fun onWindow(service: AccessibilityService, pkg: String, className: String) {
        if (!enabled) return
        if (replaceSystem && className.endsWith(SYSTEM_SWITCHER) && takeOver(service)) return
        val pm = service.packageManager
        if (runCatching { pm.getActivityInfo(ComponentName(pkg, className), 0) }.isFailure) return
        val user = android.os.Process.myUserHandle()
        val next = if (keep(pkg, service.packageName, home(service))) Key(pkg, user) else null
        main.removeCallbacksAndMessages(PICTURE)
        front = next?.takeIf { note(service, it) }
        front?.let { key -> main.postAtTime({ takePicture(service, key) }, PICTURE, SystemClock.uptimeMillis() + PICTURE_DELAY) }
    }

    /**
     * Brings Liquidy's switcher over Android's. Only while Liquidy is the home app: another launcher's users did not
     * ask for this. An accessibility service may start an activity from the background.
     */
    private fun takeOver(service: AccessibilityService): Boolean {
        if (home(service) != service.packageName) return false
        main.removeCallbacksAndMessages(PICTURE)
        front = null
        return runCatching {
            service.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(service.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_OPEN, true))
        }.onFailure { android.util.Log.w("AppSwitcher", "take over", it) }.isSuccess
    }

    /** Puts the app at the newest place. False for what has no card: no launcher icon, or a hidden app. */
    private fun note(c: Context, key: Key): Boolean {
        if (AppLocks.of(c, key.pkg, key.user) == AppLocks.State.Hidden) { seen.remove(key); return false }
        val old = seen.remove(key)
        seen[key] = old ?: Seen(Task(nextId++, launcherActivity(c, key) ?: return false, key.user))
        dismissed.remove(key)
        while (seen.size > MAX) seen.remove(seen.keys.first())
        return true
    }

    private fun launcherActivity(c: Context, key: Key): ComponentName? = runCatching {
        c.getSystemService(LauncherApps::class.java).getActivityList(key.pkg, key.user).firstOrNull()?.componentName
    }.getOrNull()

    private fun home(c: Context) = c.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName

    /**
     * The screen while [key] is still in front. Windows that block screenshots come out black, and such a picture is
     * not kept. Locked apps are never pictured.
     */
    private fun takePicture(service: AccessibilityService, key: Key) {
        if (front != key) return
        if (AppLocks.of(service, key.pkg, key.user) != AppLocks.State.Open) { seen[key]?.picture = null; return }
        if (service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
        runCatching {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, exec, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    // half size: a card is smaller than the screen, and several pictures stay in memory
                    val small = runCatching {
                        val full = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        r.hardwareBuffer.close()
                        full?.let { Bitmap.createScaledBitmap(it, maxOf(1, it.width / 2), maxOf(1, it.height / 2), true) }
                    }.onFailure { android.util.Log.w("AppSwitcher", "picture", it) }.getOrNull() ?: return
                    val black = isBlack(small)
                    main.post { if (front == key) { if (black) seen[key]?.picture = null else store(key, small) } }
                }
                override fun onFailure(errorCode: Int) { android.util.Log.i("AppSwitcher", "no picture of ${key.pkg}: $errorCode") }
            })
        }.onFailure { android.util.Log.w("AppSwitcher", "picture", it) }
    }

    /** Nothing but black between the status bar and the navigation bar. */
    internal fun isBlack(b: Bitmap): Boolean {
        for (y in b.height / 10 until b.height * 9 / 10 step 7) for (x in 0 until b.width step 7) {
            val c = b.getPixel(x, y)
            if (maxOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF) > 8) return false
        }
        return true
    }

    private fun store(key: Key, picture: Bitmap) {
        if (!enabled) return
        val s = seen[key] ?: return
        s.picture = picture
        seen.values.reversed().filter { it.picture != null }.drop(MAX_PICTURES).forEach { it.picture = null }
        if (open && !real) pictures[s.task.id] = picture.asImageBitmap()
    }

    /** Apps opened before Liquidy started, from usage access if the user turned it on. Oldest go behind what we saw. */
    private fun addFromUsage(c: Context) {
        if (!ScreenTime.granted(c)) return
        val own = c.packageName
        val home = home(c)
        val now = System.currentTimeMillis()
        val events = runCatching { c.getSystemService(UsageStatsManager::class.java).queryEvents(now - USAGE_WINDOW, now) }
            .getOrNull() ?: return
        val last = HashMap<String, Long>()
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last[e.packageName] = e.timeStamp
        val user = android.os.Process.myUserHandle()
        val older = LinkedHashMap<Key, Seen>()
        for ((pkg, time) in last.entries.sortedBy { it.value }) {
            val key = Key(pkg, user)
            if (!keep(pkg, own, home) || key in seen || time <= (dismissed[key] ?: 0L)) continue
            if (AppLocks.of(c, pkg, user) == AppLocks.State.Hidden) continue
            older[key] = Seen(Task(nextId++, launcherActivity(c, key) ?: continue, user))
        }
        if (older.isEmpty()) return
        val newer = LinkedHashMap(seen)
        seen.clear(); seen.putAll(older); seen.putAll(newer)
        while (seen.size > MAX) seen.remove(seen.keys.first())
    }

    /** Is there any way to know which apps were opened? */
    fun canList(c: Context) = ShizukuShell.ready || PowerButtonService.enabled(c) || ScreenTime.granted(c) || seen.isNotEmpty()

    /** Shows the switcher: Android's list with Shizuku, else our own. */
    fun show(c: Context) {
        ShizukuShell.refresh()
        val mine = ++generation
        tasks = null; pictures.clear(); closing.clear(); open = true
        real = ShizukuShell.ready
        if (!real) {
            addFromUsage(c)
            val list = seen.values.reversed().filter { AppLocks.of(c, it.task.component.packageName, it.task.user) != AppLocks.State.Hidden }
            list.forEach { s ->
                // an app locked since its picture was taken shows none
                if (AppLocks.of(c, s.task.component.packageName, s.task.user) != AppLocks.State.Open) s.picture = null
                s.picture?.let { pictures[s.task.id] = it.asImageBitmap() }
            }
            tasks = list.map { it.task }
            return
        }
        val own = c.packageName
        val home = home(c)
        exec.execute {
            val list = runCatching { recent() }.onFailure { android.util.Log.w("AppSwitcher", "tasks", it) }
                .getOrDefault(emptyList()).filter { keep(it.component.packageName, own, home) }
            main.post { if (mine == generation) tasks = list }
            for (t in list) {
                if (mine != generation) return@execute
                val bitmap = runCatching { picture(t.id) }.onFailure { android.util.Log.w("AppSwitcher", "picture", it) }.getOrNull()
                    ?: continue
                main.post { if (mine == generation) pictures[t.id] = bitmap.asImageBitmap() }
            }
        }
    }

    internal fun keep(pkg: String, own: String, home: String?) = pkg != own && pkg != home

    fun close() {
        if (!open) return
        generation++
        open = false; tasks = null; pictures.clear(); closing.clear()
    }

    /** Back to the app. Without Shizuku it is started like from its icon, which returns to where it was left. */
    fun resume(c: Context, t: Task) {
        val fromAndroid = real
        close()
        if (!fromAndroid) {
            runCatching { c.getSystemService(LauncherApps::class.java).startMainActivity(t.component, t.user, null, null) }
                .onFailure { android.util.Log.w("AppSwitcher", "resume", it) }
            return
        }
        exec.execute {
            runCatching { call("startActivityFromRecents") { if (it == Int::class.javaPrimitiveType) t.id else null } }
                .onFailure { android.util.Log.w("AppSwitcher", "resume", it) }
        }
    }

    /** Swiped away. With Shizuku the app is quit like in Android's switcher; else only its card goes. */
    fun quit(t: Task) {
        closing.add(t.id)
        tasks = tasks?.filter { it.id != t.id }
        pictures.remove(t.id)
        if (!real) {
            val key = Key(t.component.packageName, t.user)
            seen.remove(key); dismissed[key] = System.currentTimeMillis()
            if (front == key) front = null
            return
        }
        exec.execute {
            runCatching { call("removeTask") { if (it == Int::class.javaPrimitiveType) t.id else null } }
                .onFailure { android.util.Log.w("AppSwitcher", "quit", it) }
        }
    }

    // ── Android's task service through Shizuku ──────────────────────────────────────────

    private val service: Any by lazy {
        HiddenApiBypass.addHiddenApiExemptions("Landroid/app/IActivityTaskManager", "Landroid/window/TaskSnapshot",
            "Landroid/content/pm/ParceledListSlice", "Landroid/app/TaskInfo", "Landroid/app/ActivityManager", "Landroid/os/UserHandle")
        val binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("activity_task"))
        Class.forName("android.app.IActivityTaskManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    /**
     * Calls the hidden method [name]. [arg] gives the value per parameter type (null = that type's "nothing"), so a
     * parameter added by a newer Android doesn't break the call.
     */
    private fun call(name: String, arg: (Class<*>) -> Any?): Any? {
        val m = Class.forName("android.app.IActivityTaskManager").methods.first { it.name == name }
        val args = m.parameterTypes.map { type ->
            arg(type) ?: when (type) {
                Int::class.javaPrimitiveType -> 0
                Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        }
        return m.invoke(service, *args.toTypedArray())
    }

    private fun recent(): List<Task> {
        val user = android.os.Process.myUid() / UID_PER_USER
        var ints = 0
        // getRecentTasks(maxNum, flags, userId)
        val slice = call("getRecentTasks") {
            if (it != Int::class.javaPrimitiveType) null
            else when (ints++) { 0 -> MAX; 1 -> ActivityManager.RECENT_IGNORE_UNAVAILABLE; else -> user }
        } ?: return emptyList()
        val list = slice.javaClass.getMethod("getList").invoke(slice) as List<*>
        return list.filterIsInstance<ActivityManager.RecentTaskInfo>().mapNotNull { info ->
            val component = info.baseActivity ?: info.baseIntent.component ?: return@mapNotNull null
            val owner = runCatching { info.javaClass.getField("userId").getInt(info) }.getOrDefault(user)
            Task(info.taskId, component, UserHandle.getUserHandleForUid(owner * UID_PER_USER))
        }
    }

    /**
     * Android's stored picture of the task. For a window that blocks screenshots it holds a blank stand-in that is not
     * a "real" snapshot; those are dropped.
     */
    private fun picture(id: Int): Bitmap? {
        var ints = 0
        val snapshot = call("getTaskSnapshot") { if (it == Int::class.javaPrimitiveType && ints++ == 0) id else null } ?: return null
        val type = snapshot.javaClass
        val buffer = type.getMethod("getHardwareBuffer").invoke(snapshot) as? android.hardware.HardwareBuffer ?: return null
        return try {
            if (type.getMethod("isRealSnapshot").invoke(snapshot) != true) null
            else Bitmap.wrapHardwareBuffer(buffer, type.getMethod("getColorSpace").invoke(snapshot) as? android.graphics.ColorSpace)
        } finally {
            buffer.close() // the bitmap keeps its own hold on the memory
        }
    }

    private const val UID_PER_USER = 100_000
}
