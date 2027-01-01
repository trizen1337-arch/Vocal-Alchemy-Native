package org.paw.app.barvis

// The tutorials Deivox already has, in one place Barvis and both interfaces can
// ask about. The picture lessons stay in lessons.json; this adds the words
// people use for them and keeps unavailable lessons out of answers.

enum class TutorialPlatform(val label: String) { Android("Android"), Web("Web"), Windows("Windows") }

sealed interface TutorialDestination {
    data class Lesson(val id: String) : TutorialDestination
    data class Guide(val id: String) : TutorialDestination
}

/** [needsLessonsGate] is true while the tutorial follows the existing picture-lesson switch. */
class Tutorial(
    val id: String,
    val title: String,
    val description: String,
    val aliases: List<String>,
    val destination: TutorialDestination,
    val platforms: List<TutorialPlatform> = TutorialPlatform.entries,
    val prerequisites: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val capabilities: List<String> = listOf("open", "explain"),
    val permissions: List<String> = emptyList(),
    val needsLessonsGate: Boolean = false,
) {
    fun available(lessonsOpen: Boolean): Boolean = !needsLessonsGate || lessonsOpen
}

object Tutorials {
    val guide: Tutorial = Tutorial(
        id = "first_recording",
        title = "Your first recording",
        description = "A guided walk through a song, a voice track, the microphone, monitoring, one take and hearing it back. You tap every recording button; nothing starts or saves for you.",
        aliases = listOf("first recording", "record for the first time", "first take", "first vocal", "record my first song", "recording guide"),
        destination = TutorialDestination.Guide("first_recording"),
        prerequisites = listOf("No song is required; the guide can open a new vocal song."),
        steps = listOf("Open a song", "Choose a voice track", "Allow the microphone and choose input", "Check monitoring", "Start recording", "Stop recording", "Play the take back", "Save and finish"),
        capabilities = listOf("open", "explain", "guide", "resume", "cancel", "minimize", "return to Studio"),
        permissions = listOf("Microphone, asked only when monitoring or recording is requested."),
    )

    val all: List<Tutorial> = listOf(
        guide,
    Tutorial(
        id = "lesson_1",
        title = "Get in",
        description = "Make your account. It is free.",
        aliases = listOf("get in", "create account", "make account", "sign up", "join deivox", "account lesson"),
        destination = TutorialDestination.Lesson("1"),
        steps = listOf("Open Deivox, then tap Feed.", "New here? Tap the first button.", "Fill in these boxes.", "Add your birthday, then tap Join.", "Save this code somewhere safe.", "You're in! These buttons take you everywhere."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_2",
        title = "Make your first song",
        description = "Pick a beat, press the red button, sing or rap.",
        aliases = listOf("make your first song", "first song", "record first song", "make a song", "record a song", "sing", "rap", "red button", "find a beat"),
        destination = TutorialDestination.Lesson("2"),
        steps = listOf("Tap the big + button.", "Tap Find a beat.", "Tap play to hear a beat. Like it? Tap its name.", "Tap Record on it.", "Headphones on. Tap the red button.", "Tap Record and go!", "Done? Tap the red button again.", "Go back to the start, then press play."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_3",
        title = "Make your voice sound good",
        description = "You are still in your song. Nothing here can break it.",
        aliases = listOf("make your voice sound good", "voice sound good", "tune voice", "make voice sound good", "effects basics", "voice sound"),
        destination = TutorialDestination.Lesson("3"),
        steps = listOf("Tap Effects.", "Tap a name to try that sound.", "Want more or less of it? Turn a knob.", "A bit off key? Tap Tune.", "Turn this on.", "Too loud or too quiet? Tap the sliders.", "Tap Mix for me.", "Tap Keep it."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_4",
        title = "Put your song out",
        description = "Name it, post it, send it to your friends.",
        aliases = listOf("put your song out", "put song out", "post song", "share song", "release song", "send song to friends"),
        destination = TutorialDestination.Lesson("4"),
        steps = listOf("Tap the arrow at the top.", "Tap Post to Deivox.", "Give it a name, then tap Post it.", "First time? Read the house rules, then accept.", "It's up! Now tap Share.", "Tap Send a link and text it to your friends."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_5",
        title = "Find songs and people",
        description = "Hear what others make, and follow who you like.",
        aliases = listOf("find songs and people", "find songs", "find people", "search people", "discover songs", "follow people"),
        destination = TutorialDestination.Lesson("5"),
        steps = listOf("Tap Discover.", "Just want to listen? Tap play on the radio.", "Looking for someone? Type a name, then tap it.", "Tap Follow to keep up with them.", "Back in your Feed, tap the thumb on songs you like."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_6",
        title = "Judge songs, get judged",
        description = "Score a song for someone. Then someone scores yours.",
        aliases = listOf("judge songs, get judged", "judge songs", "get judged", "how judging works", "rate songs", "get feedback"),
        destination = TutorialDestination.Lesson("6"),
        steps = listOf("Tap Judge now.", "Tap Go. A song starts to play.", "Slide these three to score it.", "Say what works and what could be better.", "Keep listening until this turns gold. Then tap it.", "Now you see whose song it was."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_7",
        title = "Make a beat the easy way",
        description = "No skills needed. Deivox makes it, you pick.",
        aliases = listOf("make a beat the easy way", "make a beat", "easy beat", "beat maker", "generate beat", "first beat"),
        destination = TutorialDestination.Lesson("7"),
        steps = listOf("Tap the big + button.", "Tap Make a beat.", "Pick a style. The beat plays by itself.", "Not feeling it? Tap Another.", "Love it? Tap Open in the studio.", "Add your voice: tap the red button, then Record."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_8",
        title = "Build your own drums",
        description = "Put every hit where you want it.",
        aliases = listOf("build your own drums", "build drums", "drum pattern", "drum grid", "program drums", "make drums"),
        destination = TutorialDestination.Lesson("8"),
        steps = listOf("Tap Studio, then Start empty.", "Tap Beats.", "Tap + Beat track.", "Tap a box. The sound plays at that moment.", "Tap the green play button to hear it.", "Tap Place four times."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_9",
        title = "Add a melody by hand",
        description = "You are still in the song from lesson 8.",
        aliases = listOf("add a melody by hand", "add melody", "melody by hand", "draw notes", "piano roll", "write melody"),
        destination = TutorialDestination.Lesson("9"),
        steps = listOf("Tap the little + next to Beats 1.", "Tap Instrument.", "Pick a sound, then tap the X.", "Tap Notes.", "Tap Draw notes.", "Tap the grid to place notes.", "Tap the green play button to hear it."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_10",
        title = "Coming from BandLab?",
        description = "You know most of this already. Here is where it sits.",
        aliases = listOf("coming from bandlab?", "bandlab", "coming from bandlab", "switch from bandlab", "bandlab to deivox"),
        destination = TutorialDestination.Lesson("10"),
        steps = listOf("Your Library is the Studio tab.", "Add Track is this +.", "Voice, instruments, drums, sampler: all here.", "Bring a BandLab song over with Import.", "AutoPitch is called Tune.", "Effects and presets are here.", "Mix View is the sliders.", "Done? The arrow posts it or saves it as a file."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_11",
        title = "Say the sound you want",
        description = "Type it in your own words. Deivox builds the effects.",
        aliases = listOf("say the sound you want", "say the sound", "describe sound", "say it", "type sound words", "effects by words"),
        destination = TutorialDestination.Lesson("11"),
        steps = listOf("Tap Effects.", "Tap Say it.", "Tap here and type the sound you want.", "Tap Make.", "Press play to hear it.", "Tap Compare dry to hear your plain voice.", "Love it? Tap Save as mine."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_12",
        title = "Add one effect",
        description = "You are in your song, with Effects open.",
        aliases = listOf("add one effect", "add effect", "reverb", "echo", "one effect"),
        destination = TutorialDestination.Lesson("12"),
        steps = listOf("Slide this row to the end.", "Tap Add.", "Tap One knob.", "Tap the one you want.", "Turn the knob until it sounds right.", "Flip this to hear it off and on.", "Don't like it? Tap Remove."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_13",
        title = "Fix a problem",
        description = "Tap Effects, then Add, and type the name you see here.",
        aliases = listOf("fix a problem", "fix sound problem", "troubleshoot effect", "problem with sound"),
        destination = TutorialDestination.Lesson("13"),
        steps = listOf("Tap Effects, then Add, and type a name.", "Noise between your words? Noise gate.", "Words sound muddy? Clearer.", "Sharp S sounds? De-esser.", "Some words too loud, some too quiet? Leveller.", "Voice sounds thin? Doubler.", "Sounds too dry? Reverb.", "Beat covers your voice? Make room, on the beat."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_14",
        title = "What the effects do",
        description = "Tap Effects, then Add. These are the groups you see.",
        aliases = listOf("what the effects do", "what effects do", "effects explained", "effect types", "learn effects"),
        destination = TutorialDestination.Lesson("14"),
        steps = listOf("One knob: quick and easy.", "Tone: brighter, darker or cleaner.", "Dynamics: evens out loud and quiet.", "Space and echo: puts a room around it.", "Grit: makes it rough.", "Movement: makes it sway and swirl.", "Voices: higher, deeper, or more of you.", "On the beat: chops it up in time.", "Level and width: louder or wider."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_15",
        title = "Change your beat",
        description = "Make a beat as in lesson 7, then play with it.",
        aliases = listOf("change your beat", "edit a beat", "change beat", "beat variations"),
        destination = TutorialDestination.Lesson("15"),
        steps = listOf("Good drums, wrong tune? Tap New melody.", "Good tune, wrong drums? Tap New drums.", "Want it a little different? Tap Close variation.", "Liked the last one more? Tap The one before.", "Pick how long it is.", "Done? Tap Open in the studio."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_16",
        title = "Shape your beat",
        description = "Set the mood, the speed and the key yourself.",
        aliases = listOf("shape your beat", "beat mood", "beat speed", "beat key", "beat settings"),
        destination = TutorialDestination.Lesson("16"),
        steps = listOf("Tap Shape it.", "Keep what you love: tap Lock.", "Pick a mood.", "Set the energy, from calm to all out.", "Set the speed and the key.", "Putting a voice on it? Say which kind.", "Mix in a second style."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_17",
        title = "Play drums with your fingers",
        description = "Open your beat in the studio first.",
        aliases = listOf("play drums with your fingers", "play drums fingers", "finger drumming", "pads", "finger pads", "tap drums"),
        destination = TutorialDestination.Lesson("17"),
        steps = listOf("Tap Beats.", "Tap Pads.", "Press the green play button, then tap along.", "Keep Tidy on. It fixes your timing.", "Want other drums? Tap the name of the kit.", "Tap a kit to try it.", "Tap Sound to change one drum.", "Turn Pitch, or tap Change for another sound."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_18",
        title = "Build a song from parts",
        description = "Each part, like a verse or a hook, is a pattern.",
        aliases = listOf("build a song from parts", "build song from parts", "song parts", "patterns", "arrange song", "pattern song"),
        destination = TutorialDestination.Lesson("18"),
        steps = listOf("In Beats, tap the name of the pattern.", "Tap a part to open it.", "Tap Copy to make a new version.", "Tap boxes to change it.", "Tap Place."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_19",
        title = "Cut a recording into pieces",
        description = "Take out the gaps, or move and play the pieces.",
        aliases = listOf("cut a recording into pieces", "cut recording", "chop recording", "cut into pieces", "edit recording", "chop vocals"),
        destination = TutorialDestination.Lesson("19"),
        steps = listOf("Tap your recording.", "Tap the three dots.", "Tap Chop.", "Pick how to cut it.", "Want more or fewer pieces? Slide Cuts.", "Want to play them like drums? Put them on pads.", "Tap Hear it. Happy? Tap Chop."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    Tutorial(
        id = "lesson_20",
        title = "Finish it with mastering",
        description = "The last touch: it makes your song loud and even.",
        aliases = listOf("finish it with mastering", "mastering", "master song", "finish song", "make song loud", "final mix"),
        destination = TutorialDestination.Lesson("20"),
        steps = listOf("Tap the three dots at the top.", "Tap Mastering.", "Tap a style.", "Press play to hear it.", "Turn the knob for more or less.", "Tap Apply."),
        capabilities = listOf("open lesson", "show steps"),
        needsLessonsGate = true,
    ),
    )

    /** Combined with the existing default-off lesson switch; the first-recording guide is always safe to offer. */
    fun available(lessonsOpen: Boolean): List<Tutorial> = all.filter { it.available(lessonsOpen) }

    fun byId(id: String): Tutorial? = all.firstOrNull { it.id == id }

    fun lesson(id: String): Tutorial? = all.firstOrNull {
        val d = it.destination
        d is TutorialDestination.Lesson && d.id == id
    }

    private val OPENING = Regex("\\b(?:open|start|play|show|launch|go to|take me to|begin|run)\\b", RegexOption.IGNORE_CASE)
    private val TRIGGER = Regex("\\b(?:tutorial|tutorials|lesson|lessons|walkthrough|walk-through|step[- ]by[- ]step|first recording|first time recording|record(?:ing)? (?:for|my) (?:the )?first time|record my first song|start recording guide|record guide|recording guide|first vocal)\\b", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("\\b(?:lesson|tutorial)\\s*#?\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val STOP = Regex("\\b(?:a|an|the|about|on|for|with|to|how|do|i|my|me|please|pls|can|you|show|open|start|play|launch|take|go|begin|run|explain|teach|walkthrough|walk-through|step|steps|by|tutorial|tutorials|lesson|lessons|guide\\s+me\\s+through|guide)\\b", RegexOption.IGNORE_CASE)

    private fun words(text: String): List<String> = text.lowercase()
        .replace('’', '\'')
        .replace(Regex("[^a-z0-9' -]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .split(' ')
        .filter { it.isNotEmpty() }

    private fun clean(text: String): String = STOP.replace(text.lowercase().replace('’', '\''), " ")
        .replace(Regex("[^a-z0-9' -]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun score(t: Tutorial, said: String): Int {
        val text = " " + words(said).joinToString(" ") + " "
        if (text.trim().isEmpty()) return 0
        var best = 0
        for (alias in t.aliases) {
            val a = words(alias)
            if (a.isEmpty()) continue
            val phrase = " " + a.joinToString(" ") + " "
            if (text.contains(phrase)) best = maxOf(best, 100 + phrase.length)
            val saidWords = words(said).toSet()
            val hits = a.count { it in saidWords }
            if (hits == a.size && hits > 0) best = maxOf(best, 50 + hits * 4)
            else if (hits >= 2) best = maxOf(best, hits * 6)
        }
        return best
    }

    private fun matched(line: String): Tutorial? {
        val said = clean(line)
        if (said.isEmpty()) return null
        return all.map { it to score(it, said) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }

    private fun choices(list: List<Tutorial>, main: Boolean = false): List<Choice> =
        list.mapIndexed { i, t ->
            val target = t.destination
            when (target) {
                is TutorialDestination.Lesson -> Choice(t.title, tutorial = t.id, main = main && i == 0)
                is TutorialDestination.Guide -> Choice(t.title, guide = t.id, main = main && i == 0)
            }
        }

    private fun opening(t: Tutorial, lead: Boolean): Reply {
        val d = t.destination
        return if (lead) when (d) {
            is TutorialDestination.Lesson -> Reply("Opening “${t.title}”.", tutorial = t.id, took = "tutorial:" + t.id)
            is TutorialDestination.Guide -> Reply("Starting “${t.title}”.", guide = t.id, took = "tutorial:" + t.id)
        } else {
            val button = when (d) {
                is TutorialDestination.Lesson -> Choice("Open lesson", tutorial = t.id, main = true)
                is TutorialDestination.Guide -> Choice("Start guide", guide = t.id, main = true)
            }
            Reply(t.description, title = t.title, buttons = listOf(button), took = "tutorial:" + t.id)
        }
    }

    private fun unavailable(t: Tutorial, open: List<Tutorial>): Reply {
        val buttons = open.mapIndexed { i, x ->
            when (val d = x.destination) {
                is TutorialDestination.Lesson -> Choice(x.title, tutorial = x.id, main = i == 0)
                is TutorialDestination.Guide -> Choice(x.title, guide = x.id, main = i == 0)
            }
        }
        val text = if (open.isEmpty()) "“${t.title}” isn't available in this build."
        else "“${t.title}” isn't switched on in this build. ${if (open.size == 1) "The first-recording guide is ready." else "These tutorials are ready:"}"
        return Reply(text, buttons = buttons.take(12), took = "tutorial:unavailable")
    }

    /** Returns null for every line that is not a tutorial request, so the normal ear is untouched. */
    fun reply(line: String, lessonsOpen: Boolean, taking: Boolean = false): Reply? {
        if (taking) return null
        val trigger = TRIGGER.containsMatchIn(line)
        val number = NUMBER.find(line)?.groupValues?.getOrNull(1)
        val firstRecording = Regex("\\b(?:first recording|first time recording|record(?:ing)? (?:for|my) (?:the )?first time|record my first song|start recording guide|record guide|recording guide|first vocal)\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)
        if (!trigger && number == null) return null
        val open = available(lessonsOpen)

        if (firstRecording && !Regex("\\b(?:lesson|tutorial)\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) {
            val guide = byId("first_recording") ?: return null
            return opening(guide, OPENING.containsMatchIn(line))
        }
        if (number != null) {
            val t = lesson(number)
            if (t == null) {
                return Reply("There is no lesson $number.", buttons = choices(open).take(12), took = "tutorial:none")
            }
            if (!t.available(lessonsOpen)) return unavailable(t, open)
            return opening(t, true)
        }
        val t = matched(line)
        if (t != null) {
            if (!t.available(lessonsOpen)) {
                val onlyGuide = open.filter { it.id == "first_recording" }
                return unavailable(t, onlyGuide)
            }
            return opening(t, OPENING.containsMatchIn(line))
        }
        val askedList = Regex("\\b(?:what|which|show|list|any|all|available)\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) ||
            words(clean(line)).isEmpty()
        if (askedList) {
            val text = if (open.isEmpty()) "No tutorials are switched on in this build."
            else if (open.size == 1) "This build has the first-recording guide switched on."
            else "${open.size} tutorials are switched on in this build."
            return Reply(text, title = "Tutorials", buttons = choices(open, main = true).take(12), took = "tutorial:list")
        }
        return Reply(
            "I couldn't find that tutorial.",
            title = "Tutorials",
            buttons = choices(open, main = true).take(12),
            took = "tutorial:none",
        )
    }


}
