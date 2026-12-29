package java.util.concurrent.atomic

/** [shared] is what the engine sees: it can be raised while a call runs. */
class AtomicBoolean(value: Boolean = false) {
    val shared: dynamic = js("({})")
    init { shared.value = value; shared.raised = null }
    fun get(): Boolean = shared.value as Boolean
    fun set(v: Boolean) { shared.value = v; if (shared.raised != null) shared.raised(v) }
}
class AtomicLong(private var v: Long) { fun incrementAndGet() = ++v; fun get() = v }

/** The browser controller runs on one JS thread, including resumed saves. */
class AtomicInteger(private var v: Int = 0) {
    fun incrementAndGet() = ++v
    fun get() = v
}
