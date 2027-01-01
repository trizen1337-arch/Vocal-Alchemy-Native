import org.paw.app.barvis.Act
import org.paw.app.barvis.BARVIS_ASKS
import org.paw.app.barvis.BARVIS_LINE
import org.paw.app.barvis.Barvis
import org.paw.app.barvis.Done
import org.paw.app.barvis.EXAMPLES_IN_APP
import org.paw.app.barvis.HowTo
import org.paw.app.barvis.Miss
import org.paw.app.barvis.Next
import org.paw.app.barvis.Reply
import org.paw.app.barvis.SmallEar
import org.paw.app.barvis.Step
import org.paw.app.barvis.Where
import org.paw.app.barvis.explain
import org.paw.app.barvis.nextOutside
import org.paw.app.barvis.packed
import org.paw.app.barvis.plainName
import org.paw.app.barvis.reply
import org.paw.app.barvis.spoken
import org.paw.app.barvis.runSteps
import org.paw.app.barvis.unpacked
import org.paw.app.listener.SongMeasure

// What the pages can ask of him, in things JavaScript knows. A step is
// {id, slot, title, kind, inSong}, a button {label, steps, how, main}.

private fun obj(vararg of: Pair<String, dynamic>): dynamic { val o = js("({})"); for ((k, v) in of) o[k] = v; return o }
private fun Step.out(): dynamic = obj("id" to act.id, "slot" to slot, "title" to act.title, "kind" to act.kind.name, "inSong" to act.inSong)
private fun List<Step>.out(): dynamic = map { it.out() }.toTypedArray()
private fun steps(a: dynamic): List<Step> = (a.unsafeCast<Array<dynamic>>()).mapNotNull { s -> Act.byId[s.id as String]?.let { Step(it, (s.slot as? String).orEmpty()) } }
private fun Next.out(): dynamic = obj("why" to why, "ways" to ways.map { (label, s) -> arrayOf<dynamic>(label, s.out()) }.toTypedArray())
private fun where(w: dynamic) = if (w == "song") Where.Song else Where.App
private fun Reply.out(): dynamic = obj(
    "text" to text, "title" to title, "go" to go.out(), "examples" to examples, "took" to took,
    "tutorial" to tutorial, "guide" to guide,
    "buttons" to buttons.map { obj("label" to it.label, "steps" to it.steps.out(), "how" to it.how?.id, "main" to it.main, "tutorial" to it.tutorial, "guide" to it.guide) }.toTypedArray(),
)

fun main() {
    // Stereo at 48 kHz, piece by piece, and at the end what was measured, or why it wasn't.
    js("globalThis").deivoxSongFacts = { val f = SongMeasure { js("performance.now()").unsafeCast<Double>() }; obj("add" to { both: FloatArray, frames: Int -> f.add(both, frames) }, "json" to { f.finish() ?: "null" }, "why" to { f.why }) }
    js("globalThis").deivoxBarvis = { table: ByteArray?, lessonsOpen: Boolean? ->
        val b = Barvis(table?.let { t -> runCatching { SmallEar(t) }.getOrNull() }) {
            js("typeof globalThis.deivoxVst3 !== 'undefined' && !!globalThis.deivoxVst3 && typeof globalThis.deivoxVst3.control === 'function'") as Boolean
        }
        val lessons = lessonsOpen ?: true
        obj(
            "reply" to { line: String, at: dynamic, names: Array<String>, newest: String?, taking: Boolean -> b.reply(line, where(at), names.toList(), { nextOutside(newest) }, taking, lessons).out() },
            "spoken" to { line: String, names: Array<String>, newest: String? -> b.spoken(line, Where.App, names.toList(), { nextOutside(newest) }, false, lessons).out() },
            "explain" to { id: String -> HowTo.entries.firstOrNull { it.id == id }?.let { explain(it).out() } },
            "next" to { newest: String? -> nextOutside(newest).out() },
            // [act] answers {say}, {not} or null for what belongs into a song.
            "run" to { a: dynamic, act: (dynamic) -> dynamic, later: (dynamic) -> Unit ->
                val d = runSteps(steps(a), { s -> val r = act(s.out()); if (r == null) Done.Elsewhere else if (r.not != null) Done.Not(r.not as String) else Done.Yes(r.say as? String) }, { later(it.out()) })
                if (d is Done.Not) obj("not" to d.why) else obj("say" to (d as? Done.Yes)?.say)
            },
            "pack" to { a: dynamic -> steps(a).packed() },
            "unpack" to { t: String -> unpacked(t).out() },
            "miss" to { line: String, at: dynamic, took: String -> Miss(line, where(at), took).let { obj("what" to it.title, "details" to it.details) } },
            "plain" to { s: String -> plainName(s) },
            "acts" to Act.entries.map { obj("id" to it.id, "kind" to it.kind.name, "title" to it.title, "inSong" to it.inSong) }.toTypedArray(),
            "examples" to EXAMPLES_IN_APP.toTypedArray(),
            "asks" to BARVIS_ASKS,
            "line" to BARVIS_LINE,
        )
    }
}
