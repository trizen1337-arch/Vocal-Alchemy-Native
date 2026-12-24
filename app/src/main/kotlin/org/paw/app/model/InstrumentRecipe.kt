// SPDX-License-Identifier: GPL-3.0-or-later
package org.paw.app.model

import org.json.JSONObject

/** Immutable source recipe. The frozen WAV is a rebuildable derivative.
 *  Paths are derived from the verified ID, never taken from an arbitrary manifest. */
data class InstrumentRecipe(
    val id: String,
    val fontSha256: String,
    val midiSha256: String,
    val cacheSha256: String,
    val bank: Int,
    val program: Int,
    val frames: Long,
) {
    init {
        require(id.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
        require(listOf(fontSha256, midiSha256, cacheSha256).all { it.matches(Regex("[0-9a-f]{64}")) })
        require(bank in 0..16383 && program in 0..127 && frames in 1..(48000L * 60 * 30))
    }
    val directory get() = "instruments/$id"
    val font get() = "$directory/source.sf2"
    val midi get() = "$directory/source.mid"
    val cache get() = "$directory/frozen.wav"

    fun json() = JSONObject().apply {
        put("version", 1); put("id", id)
        put("fontSha256", fontSha256); put("midiSha256", midiSha256); put("cacheSha256", cacheSha256)
        put("bank", bank); put("program", program); put("frames", frames)
    }
    companion object {
        fun fromJson(o: JSONObject): InstrumentRecipe {
            require(o.getInt("version") == 1)
            return InstrumentRecipe(o.getString("id"), o.getString("fontSha256"), o.getString("midiSha256"),
                o.getString("cacheSha256"), o.getInt("bank"), o.getInt("program"), o.getLong("frames"))
        }
    }
}
