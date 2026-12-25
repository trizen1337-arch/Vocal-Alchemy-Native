// org.json over the browser's own JSON, with its rules for what is missing or
// of another kind.
package org.json

class JSONException(message: String) : Exception(message)

private fun wrap(v: dynamic): Any? = when {
    v == null -> null
    js("Array.isArray(v)") as Boolean -> JSONArray(v, 0)
    jsTypeOf(v) == "object" -> JSONObject(v, 0)
    else -> v
}
private fun plain(v: Any?): dynamic = when (v) {
    null, JSONObject.NULL -> null
    is JSONObject -> v.o
    is JSONArray -> v.a
    is Long -> v.toDouble()
    is Number -> v.also { val d = it.toDouble(); if (d.isNaN() || d.isInfinite()) throw JSONException("Forbidden numeric value: $v") }
    is Boolean, is String -> v
    is Map<*, *> -> JSONObject().also { for ((k, x) in v) it.put(k.toString(), x) }.o
    is Iterable<*> -> JSONArray(v).a
    else -> v.toString()
}
private fun num(v: Any?): Double? = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull(); else -> null }
private fun yes(v: Any?): Boolean? = when (v) { is Boolean -> v; is String -> when (v.lowercase()) { "true" -> true; "false" -> false; else -> null }; else -> null }
private fun parse(s: String, array: Boolean): dynamic {
    val v = try { js("JSON").parse(s) } catch (e: Throwable) { throw JSONException("Not JSON") }
    if (v == null || jsTypeOf(v) != "object" || js("Array.isArray")(v) as Boolean != array) throw JSONException("Not what was expected")
    return v
}
private fun write(v: dynamic, indent: Int): String = js("JSON.stringify(v, null, indent)") as String

class JSONObject internal constructor(internal val o: dynamic, @Suppress("UNUSED_PARAMETER") own: Int) {
    constructor() : this(js("({})"), 0)
    constructor(s: String) : this(parse(s, false), 0)
    constructor(m: Map<*, *>) : this(plain(m), 0)

    fun has(k: String): Boolean { val o = o; return js("Object.prototype.hasOwnProperty.call(o, k)") as Boolean }
    fun isNull(k: String) = !has(k) || o[k] == null
    fun opt(k: String): Any? = if (has(k)) wrap(o[k]) else null
    fun get(k: String): Any = opt(k) ?: throw JSONException("No value for $k")
    private fun <T> need(k: String, v: T?): T { get(k); return v ?: throw JSONException("Value at $k is of another kind") }

    fun optString(k: String, or: String = ""): String = if (!has(k)) or else opt(k)?.toString() ?: "null"
    fun optDouble(k: String, or: Double = Double.NaN): Double = num(opt(k)) ?: or
    fun optInt(k: String, or: Int = 0): Int = num(opt(k))?.toInt() ?: or
    fun optLong(k: String, or: Long = 0): Long = num(opt(k))?.toLong() ?: or
    fun optBoolean(k: String, or: Boolean = false): Boolean = yes(opt(k)) ?: or
    fun optJSONObject(k: String): JSONObject? = opt(k) as? JSONObject
    fun optJSONArray(k: String): JSONArray? = opt(k) as? JSONArray
    fun getString(k: String): String = get(k).toString()
    fun getDouble(k: String): Double = need(k, num(opt(k)))
    fun getInt(k: String): Int = need(k, num(opt(k))?.toInt())
    fun getLong(k: String): Long = need(k, num(opt(k))?.toLong())
    fun getBoolean(k: String): Boolean = need(k, yes(opt(k)))
    fun getJSONObject(k: String): JSONObject = need(k, optJSONObject(k))
    fun getJSONArray(k: String): JSONArray = need(k, optJSONArray(k))

    fun put(k: String, v: Any?): JSONObject { if (v == null) remove(k) else o[k] = plain(v); return this }
    fun remove(k: String) { val o = o; js("delete o[k]") }
    fun keys(): Iterator<String> { val o = o; return (js("Object.keys(o)").unsafeCast<Array<String>>()).iterator() }
    fun length(): Int { val o = o; return js("Object.keys(o).length") as Int }
    override fun toString() = write(o, 0)
    fun toString(indent: Int) = write(o, indent)

    companion object { val NULL = object { override fun toString() = "null" } }
}

class JSONArray internal constructor(internal val a: dynamic, @Suppress("UNUSED_PARAMETER") own: Int) {
    constructor() : this(js("[]"), 0)
    constructor(s: String) : this(parse(s, true), 0)
    constructor(all: Iterable<*>) : this(js("[]"), 0) { for (x in all) put(x) }
    constructor(all: Array<*>) : this(all.asList())

    fun length(): Int = a.length as Int
    fun opt(i: Int): Any? = if (i in 0 until length()) wrap(a[i]) else null
    fun get(i: Int): Any = opt(i) ?: throw JSONException("No value at $i")
    private fun <T> need(i: Int, v: T?): T { get(i); return v ?: throw JSONException("Value at $i is of another kind") }
    fun isNull(i: Int) = opt(i) == null
    fun optString(i: Int, or: String = ""): String = if (i !in 0 until length()) or else opt(i)?.toString() ?: "null"
    fun optDouble(i: Int, or: Double = Double.NaN): Double = num(opt(i)) ?: or
    fun optInt(i: Int, or: Int = 0): Int = num(opt(i))?.toInt() ?: or
    fun optLong(i: Int, or: Long = 0): Long = num(opt(i))?.toLong() ?: or
    fun optBoolean(i: Int, or: Boolean = false): Boolean = yes(opt(i)) ?: or
    fun optJSONObject(i: Int): JSONObject? = opt(i) as? JSONObject
    fun optJSONArray(i: Int): JSONArray? = opt(i) as? JSONArray
    fun getString(i: Int): String = get(i).toString()
    fun getDouble(i: Int): Double = need(i, num(opt(i)))
    fun getInt(i: Int): Int = need(i, num(opt(i))?.toInt())
    fun getLong(i: Int): Long = need(i, num(opt(i))?.toLong())
    fun getBoolean(i: Int): Boolean = need(i, yes(opt(i)))
    fun getJSONObject(i: Int): JSONObject = need(i, optJSONObject(i))
    fun getJSONArray(i: Int): JSONArray = need(i, optJSONArray(i))
    fun put(v: Any?): JSONArray { a.push(plain(v)); return this }
    override fun toString() = write(a, 0)
    fun toString(indent: Int) = write(a, indent)
}
