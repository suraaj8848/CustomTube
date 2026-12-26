package app.vidora

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry

/** Uses the app like a person: finds things by their name and touches the screen. */
open class Hands {
    val i = InstrumentationRegistry.getInstrumentation(); val c = i.targetContext; val ui = i.uiAutomation
    lateinit var a: MainActivity
    val vm: Vm get() = ViewModelProvider(a)[Vm::class.java]
    fun open() { a = i.startActivitySync(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity; Thread.sleep(600) }
    fun say(s: String) { Log.i("VT", s) }
    fun <T> main(run: () -> T): T { var r: Result<T>? = null; i.runOnMainSync { r = runCatching(run) }; return r!!.getOrThrow() }
    fun wait(seconds: Double = 6.0, what: () -> Boolean): Boolean { val end = SystemClock.uptimeMillis() + (seconds * 1000).toLong(); while (true) { if (runCatching { main(what) }.getOrDefault(false)) return true; if (SystemClock.uptimeMillis() > end) return false; Thread.sleep(60) } }

    private fun nodes(): List<AccessibilityNodeInfo> { if (android.os.Build.VERSION.SDK_INT >= 34) ui.clearCache(); val l = ArrayList<AccessibilityNodeInfo>(); fun walk(n: AccessibilityNodeInfo?) { n ?: return; l += n; for (k in 0 until n.childCount) runCatching { walk(n.getChild(k)) } }; ui.windows.ifEmpty { null }?.forEach { walk(it.root) } ?: walk(ui.rootInActiveWindow); return l }
    private fun name(n: AccessibilityNodeInfo) = runCatching { listOfNotNull(n.text?.toString(), n.contentDescription?.toString()) }.getOrDefault(emptyList())
    fun see(text: String, part: Boolean = false): Rect? = nodes().firstOrNull { n -> n.isVisibleToUser && name(n).any { if (part) it.contains(text) else it == text } }?.let { Rect().apply(it::getBoundsInScreen) }
    /** Whether something is on the screen as it should be. Android tells about changes a little late. */
    fun isThere(on: Boolean, text: String, part: Boolean = false) { val end = SystemClock.uptimeMillis() + 2000; while ((see(text, part) != null) != on) { check(SystemClock.uptimeMillis() < end) { "“$text” should ${if (on) "" else "not "}be there: ${screen()}" }; Thread.sleep(80) } }
    /** Only between the heading and the bottom bar. */
    fun inPage(text: String): Rect? = nodes().filter { n -> n.isVisibleToUser && text in name(n) }.map { Rect().apply(it::getBoundsInScreen) }.firstOrNull { it.centerY() in 230..2130 }
    fun shows(text: String, seconds: Double = 4.0, part: Boolean = false): Boolean { val end = SystemClock.uptimeMillis() + (seconds * 1000).toLong(); while (true) { if (see(text, part) != null) return true; if (SystemClock.uptimeMillis() > end) return false; Thread.sleep(80) } }
    fun tap(text: String, seconds: Double = 5.0, part: Boolean = false) { check(shows(text, seconds, part)) { "Not on the screen: $text. There is: " + nodes().flatMap(::name).take(40) }; val r = see(text, part)!!; tap(r.exactCenterX(), r.exactCenterY()) }

    fun screen() = nodes().filter { it.isVisibleToUser }.flatMap(::name).take(45).toString()
    private fun event(down: Long, act: Int, vararg p: Pair<Float, Float>) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), act, p.size, Array(p.size) { k -> MotionEvent.PointerProperties().apply { id = k; toolType = MotionEvent.TOOL_TYPE_FINGER } }, Array(p.size) { k -> MotionEvent.PointerCoords().apply { x = p[k].first; y = p[k].second; pressure = 1f; size = 1f } }, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        ui.injectInputEvent(e, true); e.recycle()
    }
    fun tap(x: Float, y: Float) { val t = SystemClock.uptimeMillis(); event(t, MotionEvent.ACTION_DOWN, x to y); Thread.sleep(35); event(t, MotionEvent.ACTION_UP, x to y) }
    fun drag(x: Float, y: Float, x2: Float, y2: Float, ms: Long = 250, before: () -> Unit = {}) { val t = SystemClock.uptimeMillis(); event(t, MotionEvent.ACTION_DOWN, x to y)
        val n = (ms / 12).toInt(); for (k in 1..n) { Thread.sleep(10); event(t, MotionEvent.ACTION_MOVE, Pair(x + (x2 - x) * k / n, y + (y2 - y) * k / n)) }; before(); event(t, MotionEvent.ACTION_UP, x2 to y2) }
    fun hold(x: Float, y: Float, ms: Long, during: () -> Unit) { val t = SystemClock.uptimeMillis(); event(t, MotionEvent.ACTION_DOWN, x to y); Thread.sleep(ms); try { during() } finally { event(t, MotionEvent.ACTION_UP, x to y) } }
    fun pinch(x: Float, y: Float, from: Float, end: Float) { val t = SystemClock.uptimeMillis(); val two = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT); val up = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        event(t, MotionEvent.ACTION_DOWN, x - from to y); event(t, two, x - from to y, x + from to y); for (k in 1..15) { Thread.sleep(12); val d = from + (end - from) * k / 15; event(t, MotionEvent.ACTION_MOVE, x - d to y, x + d to y) }; event(t, up, x - end to y, x + end to y); event(t, MotionEvent.ACTION_UP, x - end to y) }
    fun back() { ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }
    fun home() { ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }
    val width get() = a.resources.displayMetrics.widthPixels.toFloat()

    /** Sets switches for one test and puts them back. */
    fun <T> with(vararg s: Pair<Setting<*>, Any>, run: () -> T): T {
        val old = s.map { it.first to it.first.value!! }
        put(s.toList())
        try { return run() } finally { put(old) }
    }
    @Suppress("UNCHECKED_CAST")
    private fun put(l: List<Pair<Setting<*>, Any>>) { main { l.forEach { (x, v) -> (x as Setting<Any>).set(v) } } }
}
