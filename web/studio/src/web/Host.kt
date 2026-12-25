package web

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.Promise
import kotlinx.coroutines.suspendCancellableCoroutine

/** page/engine-host.js, once the engine runs. */
var host: dynamic = null
val store: dynamic get() = host.store

suspend fun <T> Promise<T>.wait(): T = suspendCancellableCoroutine { c -> then({ c.resume(it) }, { c.resumeWithException(it as? Exception ?: Exception(it.message ?: it.toString())) }) }
suspend fun waitFor(p: dynamic): dynamic = p.unsafeCast<Promise<dynamic>>().wait()

private fun out(code: Char, v: Any?): Any? = when (code) {
    'j' -> (v as Long).toDouble()
    'J' -> { val a = v as LongArray; val o = org.khronos.webgl.Float64Array(a.size); val d = o.asDynamic(); for (i in a.indices) d[i] = a[i].toDouble(); o }
    'c' -> (v as java.util.concurrent.atomic.AtomicBoolean).shared
    else -> v
}

private fun back(code: Char, v: dynamic): Any? = when (code) {
    'j' -> (v as Double).toLong()
    'J' -> LongArray(v.length as Int) { (v[it] as Double).toLong() }
    'S' -> v.unsafeCast<ShortArray>()
    'F' -> v.unsafeCast<FloatArray>()
    'v' -> Unit
    else -> v
}

/** One of the engine's calls; sig has a letter for each argument, see gen.mjs. */
fun call(name: String, sig: String, ret: String, vararg args: Any?): Any? {
    val given = Array(args.size) { out(sig[it], args[it]) }
    val got = host.call.apply(host, arrayOf<Any?>(name, sig, ret) + given)
    // Arrays the engine answers in: numbers come back as the page has them.
    for (i in args.indices) if (sig[i] == 'J' && name == "engineState") { val a = args[i] as LongArray; val d = given[i].asDynamic(); for (k in a.indices) a[k] = (d[k] as Double).toLong() }
    return back(ret[0], got)
}

suspend fun callSlow(name: String, sig: String, ret: String, vararg args: Any?): Any? {
    val given = Array(args.size) { out(sig[it], args[it]) }
    return back(ret[0], waitFor(host.callSlow.apply(host, arrayOf<Any?>(name, sig, ret) + given)))
}

object Sound {
    suspend fun openStreams(inputDeviceId: Int, outputDeviceId: Int, sampleRate: Int, builtinMic: Boolean): String =
        waitFor(host.openStreams(inputDeviceId, outputDeviceId, sampleRate, builtinMic)) as String
    fun closeStreams() { host.closeStreams() }
}
