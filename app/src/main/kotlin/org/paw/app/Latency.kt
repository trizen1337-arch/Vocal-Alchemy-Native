package org.paw.app

import android.content.Context
import org.paw.app.model.InputDevice
import org.paw.app.model.SAMPLE_RATE

// Round-trip latency compensation: recorded takes are shifted left on the
// timeline by this many frames.
//
// The reference interface (the M-Track Duo) uses the loopback rig's
// measurement, a real acoustic round trip and more trustworthy than what the
// streams estimate about themselves. Every other route, other interfaces
// included, uses what the open streams report, learned on
// first use and remembered per route: Bluetooth output alone runs 150-300 ms
// against USB's 10, so one global constant would place a Bluetooth overdub a
// fifth of a second late.
//
// The speaker buffer is part of that delay, and the engine changes it: short
// while the singer hears themselves, longer otherwise and after dropouts. What
// is remembered is the delay with the shortest one; [extra] is how much longer
// it is now (ST_OUTPUT_EXTRA), and is put on top again.
object Latency {

    /** Frames to shift a take left by, for the route it was recorded through:
     *  the user's own timing test when there is one, else the best estimate,
     *  plus the user's correction. */
    fun frames(context: Context, routeKey: String, reported: Int, input: InputDevice, extra: Int = extraNow()): Long {
        val base = AppPrefs.of(context).measuredLatency(pathKey(routeKey, input))?.let { it.toLong() + extra }
            ?: estimate(context, routeKey, reported, extra)
        return (base + trimMs(context, routeKey, input) * SAMPLE_RATE / 1000L).coerceAtLeast(0)
    }

    /** The correction in milliseconds; positive moves takes earlier. */
    fun trimMs(context: Context, routeKey: String, input: InputDevice): Int =
        AppPrefs.of(context).latencyTrimMs(pathKey(routeKey, input))

    fun setTrimMs(context: Context, routeKey: String, input: InputDevice, ms: Int) =
        AppPrefs.of(context).setLatencyTrimMs(pathKey(routeKey, input), ms.coerceIn(-300, 300))

    fun isMeasured(context: Context, routeKey: String, input: InputDevice): Boolean =
        AppPrefs.of(context).measuredLatency(pathKey(routeKey, input)) != null

    /** A finished timing test. It replaces the correction made before it. */
    fun setMeasured(context: Context, routeKey: String, input: InputDevice, frames: Int, extra: Int = extraNow()) {
        val prefs = AppPrefs.of(context)
        prefs.setMeasuredLatency(pathKey(routeKey, input), (frames - extra).coerceAtLeast(0))
        prefs.setLatencyTrimMs(pathKey(routeKey, input), 0)
    }

    /** Both ends count: the phone mic and an interface differ on one output. */
    private fun pathKey(routeKey: String, input: InputDevice) = "$routeKey|${input.serialize()}"

    private fun estimate(context: Context, routeKey: String, reported: Int, extra: Int): Long {
        val prefs = AppPrefs.of(context)
        if (isMeasuredPath(routeKey)) return prefs.latencyFrames.toLong() + extra
        prefs.routeLatencyFrames(routeKey)?.let { return it.toLong() + extra }
        if (reported >= 0) return reported.toLong()
        return prefs.latencyFrames.toLong() + extra
    }

    private fun extraNow(): Int = LongArray(ENGINE_STATE_SLOTS).also { Engine.engineState(it) }[ST_OUTPUT_EXTRA].toInt()

    /**
     * Remember what a route reports, once it reports anything. Called off the
     * record path so a take finalized before the stream had a timestamp still
     * leaves the next one a usable number.
     */
    fun learn(context: Context, routeKey: String, reported: Int, extra: Int = extraNow()) {
        if (reported < 0 || routeKey.isEmpty() || isMeasuredPath(routeKey)) return
        AppPrefs.of(context).setRouteLatencyFrames(routeKey, (reported - extra).coerceAtLeast(0))
    }

    /** The loopback rig only ever measured the Duo; another interface's
     *  converters and buffering differ, so its own report beats that number. */
    private fun isMeasuredPath(routeKey: String) =
        routeKey.startsWith("usb:") && routeKey.contains("M-Track", ignoreCase = true)
}
