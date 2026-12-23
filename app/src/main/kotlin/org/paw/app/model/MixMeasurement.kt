package org.paw.app.model

import org.json.JSONObject
import java.util.Locale

/** The measured float signal after all chosen mixer/master effects, before
 * PCM clipping. Null denotes no measurable signal (e.g. silence). */
data class MixMeasurement(
    val lufs: Double?, val samplePeakDbfs: Double?, val truePeakDbtp: Double?,
    val frames: Long, val clippedSamples: Long,
) {
    val silent: Boolean get() = samplePeakDbfs == null
    fun level(value: Double?, unit: String): String =
        if (value == null) "— $unit" else String.format(Locale.US, "%.1f %s", value, unit)
    companion object {
        fun parse(json: String): MixMeasurement {
            val obj = JSONObject(json)
            require(listOf("lufs", "samplePeakDbfs", "truePeakDbtp", "frames", "clippedSamples").all { obj.has(it) })
            fun level(key: String): Double? = if (obj.isNull(key)) null else
                obj.getDouble(key).also { require(it.isFinite()) }
            val frames = obj.getLong("frames")
            val clipped = obj.getLong("clippedSamples")
            require(frames > 0 && clipped >= 0 && clipped / 2 <= frames)
            val samplePeak = level("samplePeakDbfs")
            val truePeak = level("truePeakDbtp")
            require((samplePeak == null) == (truePeak == null))
            require(samplePeak == null || truePeak!! + 1e-6 >= samplePeak)
            return MixMeasurement(level("lufs"), samplePeak, truePeak, frames, clipped)
        }
    }
}
