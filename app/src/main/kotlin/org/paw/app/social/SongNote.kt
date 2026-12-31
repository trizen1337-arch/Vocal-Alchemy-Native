package org.paw.app.social

import java.io.File
import org.json.JSONObject
import org.paw.app.model.SharedLink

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
        beat?.write(o)
        goal?.write(o)
        // A phone without room must not keep a song from opening.
        runCatching { f.writeText(o.toString()) }
    }

    fun read(song: File): Pair<BeatTag?, Goal?> {
        val o = runCatching { JSONObject(File(song, NAME).readText()) }.getOrNull() ?: return null to null
        return beatOf(o) to goalOf(o)
    }

    /** Once [mix] was sent where it was meant to go, the song is a song like any other. */
    fun reached(mix: File) {
        val song = mix.parentFile?.takeIf { it.name == "mixdowns" }?.parentFile ?: return
        // Out, it is a song of one's own again.
        SharedLink.of(song)?.let { if (it.yours) SharedLink.gone(song) }
        val (beat, goal) = read(song)
        // Another take of a verse is for the same cypher.
        if (goal != null && goal !is Goal.Verse) write(song, beat, null)
    }
}

/** The goal as a few words in [o], and back again. */
internal fun Goal.write(o: JSONObject) {
    when (this) {
        is Goal.CallOut -> o.put("goal", "callout").put("who", handle ?: "").put("matchup", matchup).put("round", round).apply { if (visible) put("visible", true) }
        is Goal.Answer -> o.put("goal", "answer").put("battle", battle).put("who", against)
        is Goal.Enter -> o.put("goal", "contest").put("contest", contest).put("goalTitle", title)
        is Goal.Verse -> cypher.write(o.put("goal", "verse"))
        is Goal.Cypher -> cypher.write(o.put("goal", "cypher"))
        is Goal.Shared -> o.put("goal", "shared").put("shared", id).put("goalTitle", title)
    }
}
private fun org.paw.app.model.CypherPlan.write(o: JSONObject) { o.put("cypher", id).put("goalTitle", title).put("bpm", bpm.toDouble()).put("intro", introBars).put("bars", bars) }
private fun planOf(o: JSONObject) = org.paw.app.model.CypherPlan(o.optString("cypher"), o.optString("goalTitle"), o.optDouble("bpm", 90.0).toFloat(), o.optInt("intro"), o.optInt("bars", 8))

/** A song made for a cypher can be exported in other ways too. Only the voice by itself is the verse. */
fun Goal?.forFile(mix: File): Goal? = if (this is Goal.Verse && !Regex("( \\(\\d+\\))? verse\\.wav$").containsMatchIn(mix.name)) null else this

internal fun goalOf(o: JSONObject): Goal? = when (o.optString("goal")) {
    "callout" -> Goal.CallOut(o.optString("who").ifEmpty { null }, o.str("matchup"), o.optInt("round"), o.optBoolean("visible"))
    "answer" -> Goal.Answer(o.optString("battle"), o.optString("who"))
    // Notes from before alpha 22 have it under "title".
    "contest" -> Goal.Enter(o.optString("contest"), o.optString("goalTitle").ifEmpty { o.optString("title") })
    "verse" -> Goal.Verse(planOf(o))
    "cypher" -> Goal.Cypher(planOf(o))
    "shared" -> Goal.Shared(o.optString("shared"), o.optString("goalTitle"))
    else -> null
}

internal fun BeatTag.write(o: JSONObject) { o.put("beat", JSONObject().put("id", id).put("title", title).put("by", by?.handle ?: "").put("name", by?.displayName ?: "")) }

internal fun beatOf(o: JSONObject): BeatTag? = o.optJSONObject("beat")?.let { b -> BeatTag(b.optString("id"), b.optString("title"), b.optString("by").ifEmpty { null }?.let { Person(it, b.optString("name")) }) }
