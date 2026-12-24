package org.paw.app.social

import java.io.File
import org.json.JSONObject

/**
 * What a song in the studio is being made for: the library beat it stands on,
 * and the battle or contest it is meant for. A small file in the song's own
 * folder, beside the song and never inside it, so the studio's format stays
 * as it is and a copied folder keeps it.
 */
object SongNote {
    private const val NAME = "deivox.json"

    fun write(song: File, beat: BeatTag?, goal: Goal?) {
        val f = File(song, NAME)
        if (beat == null && goal == null) { f.delete(); return }
        val o = JSONObject()
        if (beat != null) o.put("beat", JSONObject().put("id", beat.id).put("title", beat.title).put("by", beat.by?.handle ?: "").put("name", beat.by?.displayName ?: ""))
        when (goal) {
            is Goal.CallOut -> o.put("goal", "callout").put("who", goal.handle ?: "")
            is Goal.Answer -> o.put("goal", "answer").put("battle", goal.battle).put("who", goal.against)
            is Goal.Enter -> o.put("goal", "contest").put("contest", goal.contest).put("title", goal.title)
            null -> {}
        }
        // A phone without room must not keep a song from opening.
        runCatching { f.writeText(o.toString()) }
    }

    fun read(song: File): Pair<BeatTag?, Goal?> {
        val o = runCatching { JSONObject(File(song, NAME).readText()) }.getOrNull() ?: return null to null
        val beat = o.optJSONObject("beat")?.let { b -> BeatTag(b.optString("id"), b.optString("title"), b.optString("by").ifEmpty { null }?.let { Person(it, b.optString("name")) }) }
        val goal = when (o.optString("goal")) {
            "callout" -> Goal.CallOut(o.optString("who").ifEmpty { null })
            "answer" -> Goal.Answer(o.optString("battle"), o.optString("who"))
            "contest" -> Goal.Enter(o.optString("contest"), o.optString("title"))
            else -> null
        }
        return beat to goal
    }

    /** Once [mix] was sent where it was meant to go, the song is a song like any other. */
    fun reached(mix: File) {
        val song = mix.parentFile?.takeIf { it.name == "mixdowns" }?.parentFile ?: return
        val (beat, goal) = read(song)
        if (goal != null) write(song, beat, null)
    }
}
