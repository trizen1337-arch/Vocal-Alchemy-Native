package org.paw.app.barvis

// How Barvis reads a line: the words brought to their usual spelling, and the
// cues they are held against. Plain Kotlin with nothing of Android in it, so
// the phone and the website read the same line the same way.

/** A word as it was typed, [from] until [to] in the line, and what it is taken for. */
internal class Tok(val w: String, val from: Int, val to: Int, val filler: Boolean, val fixed: Boolean = false)

/** Said by the way: skipped where a cue doesn't ask for them. */
private val FILLERS = ("a an the please pls plz yo um uh uhh er erm hmm so ok okay just like man bro bruh bruv fam dude dawg homie gang mate sis real quick quickly now rn right already asap lol ngl fr tho though " +
    "actually really kinda kindof basically well hey hi oi barvis thanks thx cap lil little bit alright aight then there here some any very too also maybe can could would will you want to let me i im going its it is be been do does did of got get gotta need needs have has my this that these those for on in at with and all up out down own one put with them us we our am are was ya yeah nah no " +
    "back again over off go").split(' ').toSet()

/** Spoken shapes brought to one: longest first. What is typed stays as it was for names. */
private val SAME: List<Pair<List<String>, List<String>>> = (
    "wanna=want to;gonna=going to;gimme=give me;gimmie=give me;lemme=let me;ima=going to;imma=going to;finna=going to;tryna=want to;tryin to=want to;trying to=want to;bout to=going to;about to=going to;whats=what is;wheres=where is;whos=who is;hows=how is;whens=when is;thats=that is;" +
    "u=you;ur=your;yr=your;r=are;wit=with;w=with;dat=that;dis=this;da=the;dem=them;dey=they;tha=the;n=and;em=them;cuz=because;cause=because;cos=because;ppl=people;peeps=people;msg=message;msgs=messages;dm=message;dms=messages;pic=picture;pics=pictures;photo=picture;photos=pictures;pfp=profile picture;selfie=picture;vid=video;" +
    "mike=mic;microphone=mic;mics=mic;vox=vocals;vocal=vocals;voices=voice;vocle=vocals;auto tune=autotune;auto tuning=autotune;auto tuned=autotune;auto tuna=autotune;auto tone=autotune;auto toon=autotune;auto tunes=autotune;autotuned=autotune;autotuning=autotune;auto=autotune;t pain=tpain;" +
    "pitch correction=autotune;pitch correct=autotune;metro gnome=metronome;metro nome=metronome;the dog=daw;the door=daw;the doll=daw;the dawg=daw;the d a w=daw;the dow=daw;" +
    "log out=logout;log me out=logout;sign me out=signout;sing me out=signout;sign out=signout;sing out=signout;log off=logout;sign off=signout;log in=login;logged in=login;sign in=login;signed in=login;log into=login;log on=login;" +
    "ad libs=adlibs;ad lib=adlibs;ad lips=adlibs;adlib=adlibs;ablibs=adlibs;hi hats=hats;hi hat=hats;hihats=hats;hihat=hats;high hats=hats;high hat=hats;808s=808;eight oh eight=808;head phones=headphones;ear phones=headphones;earphones=headphones;earbuds=headphones;airpods=headphones;air pods=headphones;buds=headphones;ear buds=headphones;" +
    "blue tooth=bluetooth;finger drums=fingerdrum;finger drum=fingerdrum;finger drumming=fingerdrum;group chat=groupchat;group chats=groupchat;gc=groupchat;insta=instagram;ig=instagram;yt=youtube;beet=beat;beets=beats;instramental=instrumental;instrumentals=beats;instrumental=beat;backing track=beat;" +
    "two step=twostep;2 step=twostep;two factor=twostep;2 factor=twostep;2fa=twostep;pass word=password;play list=playlist;play lists=playlists;time line=timeline;count in=countin;count me in=countin;count off=countin;counting in=countin;count down=countdown;leader board=leaderboard;" +
    "lay down=laydown;laying down=laydown;spit=rap;spittin=rap;spitting=rap;reverbs=reverb;verb=reverb;revurb=reverb;fx=effects;effect=effects;efx=effects;mixing board=mixer;mix board=mixer;mixing desk=mixer;sound board=mixer;soundboard=mixer;faders=mixer;fader=mixer;head set=headset;" +
    "begining=beginning;proj=project;projs=projects;lyric=lyrics;lirics=lyrics;recordings=recording;creds=credits;notis=notifications;notifs=notifications;notif=notifications;noti=notifications;notification=notifications;settins=settings;setting=settings;" +
    "acct=account;acc=account;premium=membership;pro=membership;subscription=membership;sub=membership;vip=membership;bpms=bpm;beats per minute=bpm;b p m=bpm;followas=followers;fan=followers;fans=followers;" +
    "apple phone=iphone;ipad=iphone;ios=iphone;mac=iphone;laptop=computer;pc=computer;macbook=computer;cant=can not;can't=can not;wont=will not;aint=is not;isnt=is not;doesnt=does not;dont=do not;didnt=did not;" +
    "one more time=onemoretime;run it back=runitback;run that back=runitback;run dat back=runitback;bring it back=runitback;" +
    "track 1=track_1;track 2=track_2;track 3=track_3;track 4=track_4;track one=track_1;track two=track_2;track three=track_3;vocal 2=track_2;verse 2=track_2;mut=mute;teh=the;hte=the;al=all;lop=loop;owt=out;ot=out;nwe=new;anotha=another;aint=is not;no what=know what;otto tune=autotune;retune=tune;enuff=enough;enuf=enough;foto=picture;fotos=pictures;add libs=adlibs;dubbles=doubles;dubs=doubles;comps=contests;comp=contest;faid=fade;butons=buttons;tun=turn;trun=turn;skp=skip;ned=need;ovr=over;wat=what;hw=how;opn=open;pg=page;pag=page;sum=some;sumn=something;somethin=something;nothin=nothing;evrybody=everybody;shii=shit;to loud=too loud;to quiet=too quiet;to low=too low;to high=too high"
).split(';').map { val (a, b) = it.split('='); a.split(' ') to b.split(' ') }.sortedByDescending { it.first.size }

private val SHAPES: Set<String> = SAME.flatMap { it.first }.toSet()

/** Everyday words that are no slip of the thumb for one Barvis knows. */
private val EVERYDAY = ("about above actually after again against ago alone along always another anyone anything apart around ask asked away bad because become been before behind being below best better between big black blue both boy brother brown but call called came care cash cat change chat child city clean close cold come coming cool cost could country couple crazy cut dad dark day days dead deep did died different " +
    "does dog doing done door down dream dress drink drive early earth easy eat eight either else end enough even ever every everybody everyone everything eye eyes face fact fall family far fast father feel felt few fight fill find fine fire first five food foot found four free fresh friend friends from front full fun funny game gave girl give given gold good got great green grew ground grow guess guy guys had half " +
    "hand hands happen happy hard hate hat head heard heart heat heavy held help her high him his hit hold home hope horse hot hour house huge human hurt idea into job joke keep kept kid kids kill kind king knew know lady land large last late later laugh lead learn least leave left less letter life light line list live lives living long look looking lost lot love low lunch made make many matter mean meet men might mind mine minute mom money month moon more " +
    "morning most mother mouth move much must name near neck never new next nice night nine nobody north nose not nothing number offer often old once only order other out outside own page paid pain paint paper part party past pay people perfect person phone pick picture piece pizza place plan point police poor power pretty price problem pull push queen question quite rain raise ran reach read ready real reason red rest ride road rock room rule said same sat save saw say school sea seat second " +
    "see seem seen sell send sent set seven shall she ship shirt shoes shop short should shout show shut sick side since sing sir sister sit six size skin sleep slow small smile snow soft sold somebody someone something sometimes son soon sorry sound south speak spend stand star start stay step still stood store story street strong stuff such sugar summer sun sure table take talk tall teach team tell ten than their them they thing things think third thought three through throw time today " +
    "together told tomorrow tonight took top town trade tree tried trip true trust truth try turn twenty twice two type uncle under until upon use used wait wake walk wall war warm wash watch water way wear weather week weird well went were west wet what when where which while white who whole why wife wild will win wind window wish with without woman women wonder word words work world worry worse worst worth would write wrong year years yellow yes yesterday yet young your zero " +
    "beach bears bench birth blood bone book born bread break bring burn busy buy car card carry catch chain chair cheap check chest church class clock cloud coat coffee color cook corner cream cross crowd cry cup dance deal death desk dinner dirt doctor dollar dust ear east edge egg empty enemy exam fail fake farm fat fear field film finger finish fish fit flat floor flow fly fool forget form forward freedom fuel gas gate ghost gift glass goal god grade grass gray guard gun hair hall " +
    "hear hell hero hide hill holy honey hood hospital hotel ice iron island jacket jail jump key kick kitchen kiss knee knife lake lamp language law lawyer leaf leg lesson level lie lift lion lip local lock luck machine magic mail main man map mark market marry math meal meat member metal middle midnight mile milk mirror miss mix model mood movie murder museum nation nature nerve news noise note ocean office oil opera park pass path peace pen pencil pepper piano pilot pink pipe plane plant plate " +
    "player poem poet pool post pot pound prayer present president prison proud public pure race radio rat rate record relax rent rich ring river roof root rope rose rough round row royal rush sad safe sail salt sand scared science score screen search secret seed self sense serve shade shake shape share sharp sheep shine shoot shore shoulder shower sign silence silver simple single skill sky smart smell smoke smooth snake soap social society soul soup space special speed spell spirit split spoon sport spot spring " +
    "stage stair state station steal steel stem stick stock stone storm strange stream stress strike string style subject suit sweet swim system tail tank tape taste tax taxi tea tears teeth temple test text thick thin threat ticket tie tiger tight till tip tire title tone tongue tool tooth touch tough tour tower toy track traffic train travel trick trouble truck tune tv ugly uniform university upset valley value van video view village visit visitor voice vote wage waste wave weak weapon wedding weight wheel whisper wide wine wing winner winter wire wood wool worker wound youth " +
    "bars bar beef booth crib drip drop flex grind hustle joint lane mic mixtape rap raps rapper slap studio trap verse vibe whip wack dope lit bounce bless blessed bring kanye drake spotify itunes instagram tiktok youtube soundcloud google siri alexa").split(' ').toSet()

private val NUMBERS = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen").split(' ').withIndex().associate { (i, w) -> w to i }
private val TENS = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ').withIndex().associate { (i, w) -> w to (i + 2) * 10 }

/** "One forty" is 140, "ninety two and a half" 92.5, "128" itself. Reads from [at]; gives the number and how many words it took. */
internal fun numberAt(ws: List<String>, at: Int): Pair<Float, Int>? {
    ws.getOrNull(at)?.removeSuffix("bpm")?.toFloatOrNull()?.let { return it to 1 }
    var i = at
    var n = 0
    var any = false
    while (i < ws.size) {
        val w = ws[i]
        val one = NUMBERS[w]; val ten = TENS[w]
        when {
            w == "hundred" && any -> n = if (n in 1..19) n * 100 else n
            w == "and" && any && ws.getOrNull(i + 1).let { it in NUMBERS || it in TENS } && n >= 100 -> Unit
            ten != null -> n = if (n in 1..9) n * 100 + ten else n + ten
            one != null -> n = when { !any -> one; n % 10 == 0 && one in 1..9 -> n + one; n in 1..9 && one >= 10 -> n * 100 + one; else -> return n.toFloat() to i - at }
            else -> break
        }
        any = true
        i++
    }
    if (!any) return null
    if (ws.getOrNull(i) == "and" && ws.getOrNull(i + 1) == "a" && ws.getOrNull(i + 2) == "half") return n + 0.5f to i + 3 - at
    if (ws.getOrNull(i) == "point") NUMBERS[ws.getOrNull(i + 1)]?.let { return n + it / 10f to i + 2 - at }
    return n.toFloat() to i - at
}

/** How far two words are from each other in slips: a letter too many, too few, wrong, or two that changed places. */
internal fun slips(a: String, b: String, most: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > most) return most + 1
    var before = IntArray(0)
    var last = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val row = IntArray(b.length + 1)
        row[0] = i
        for (j in 1..b.length) {
            var d = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = minOf(d, before[j - 2] + 1)
            row[j] = d
        }
        before = last
        last = row
    }
    return last[b.length]
}

/** Letters that stand in for others in artists' names: "B£NT$" is found by "bents". */
fun plainName(s: String): String = s.lowercase().map { c ->
    when (c) { '$' -> 's'; '£', '€', '3' -> 'e'; '0' -> 'o'; '1', '!' -> 'i'; '@', '4' -> 'a'; '7' -> 't'; '5' -> 's'; 'é', 'è', 'ê', 'ë' -> 'e'; 'á', 'à', 'ä', 'â', 'ã' -> 'a'; 'ñ' -> 'n'; 'ö', 'ó', 'ø', 'ô' -> 'o'; 'ü', 'ú' -> 'u'; 'í', 'ï' -> 'i'; else -> c }
}.filter { it.isLetterOrDigit() }.joinToString("")

/** Reads lines with the words of [known] at hand, for slips of the thumb. */
internal class Reader(words: Map<String, Int>) {
    private val known: Map<String, Int> = SHAPES.associateWith { 1 } + words
    private val byStart = known.keys.filter { it.length >= 4 && it.all(Char::isLetter) }.groupBy { it.length }

    fun knows(w: String): Boolean = w in known || w in EVERYDAY || w in FILLERS || w.all(Char::isDigit)

    private fun meant(w: String): String? {
        if (w.length < 4 || w in known || w in EVERYDAY || w in FILLERS || w in NUMBERS || w in TENS || !w.all(Char::isLetter)) return null
        // Stretched for effect: "stooop".
        val short = w.replace(Regex("(.)\\1{2,}"), "$1")
        if (short != w && (short in known || short in EVERYDAY)) return short
        // Plurals and "-in" for "-ing" are no slips, and go first.
        for (x in listOf(w.removeSuffix("s"), w + "s", if (w.endsWith("in")) w + "g" else w, w.removeSuffix("es"), w.removeSuffix("ed"), w.removeSuffix("d"), w.removeSuffix("ing"), w.removeSuffix("in"), w.removeSuffix("ing") + "e", w.removeSuffix("er"))) if (x != w && x in known && x.length > 2) return x
        val most = if (w.length >= 7) 2 else 1
        var best: String? = null
        var far = Float.MAX_VALUE
        for (n in w.length - most..w.length + most) for (k in byStart[n] ?: continue) {
            val d = slips(w, k, most)
            if (d > most) continue
            // The first letter is seldom the wrong one, and a common word likelier than a rare one.
            val x = d + (if (w[0] != k[0]) (if (w.length > 1 && w[1] == k[0] && w[0] == k[1]) 0.2f else 0.6f) else 0f) + (if (w.toSet() == k.toSet()) -0.3f else 0f) - minOf(known[k] ?: 0, 20) * 0.01f
            if (x < far) { far = x; best = k }
        }
        return best?.takeIf { far < most + 0.55f }
    }

    fun read(line: String): List<Tok> {
        class Raw(val w: String, val from: Int, val to: Int)
        val raw = ArrayList<Raw>()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c.isWhitespace()) { i++; continue }
            var j = i
            while (j < line.length && !line[j].isWhitespace()) j++
            // What hangs on the ends of a word isn't part of it, but a name may have a sign in it.
            var a = i; var b = j
            while (a < b && line[a] in "\"“”'‘’(),.;:!?*…") a++
            while (b > a && line[b - 1] in "\"“”'‘’(),.;:!?*…") b--
            if (b > a) {
                val w = line.substring(a, b)
                val cut = w.indexOfFirst { it == '/' || it == ',' }.takeIf { it > 0 && !w.any(Char::isDigit) }
                if (cut != null) { raw += Raw(w.substring(0, cut), a, a + cut); if (a + cut + 1 < b) raw += Raw(w.substring(cut + 1), a + cut + 1, b) } else raw += Raw(w, a, b)
            }
            i = j
        }
        val typed = raw.map { it.w.lowercase().replace("’", "").replace("'", "").replace("-", "") }
        val fixes = typed.map { if (it in SHAPES) null else meant(it) }
        val ws = typed.indices.map { fixes[it] ?: typed[it] }
        val out = ArrayList<Tok>()
        var k = 0
        while (k < raw.size) {
            val same = SAME.firstOrNull { (from, _) -> k + from.size <= ws.size && from.indices.all { ws[k + it] == from[it] } }
            if (same != null) {
                val (from, to) = same
                val end = k + from.size - 1
                to.forEachIndexed { n, w -> out += Tok(w, raw[k + minOf(n, from.size - 1)].from, raw[if (n == to.size - 1) end else k + minOf(n, from.size - 1)].to, w in FILLERS) }
                k += from.size
                continue
            }
            out += Tok(ws[k], raw[k].from, raw[k].to, ws[k] in FILLERS, fixes[k] != null)
            k++
        }
        return out
    }
}

// The cues --------------------------------------------------------------------
//
// "pull_up|open {p} page|profile": words after each other, "|" between ones
// that will do, "_" inside a phrase, "?" for one that may be missing, "*" for up
// to four words of anything, "^" and "$" for the ends of the line, and in braces
// what is taken out of it: {p} a person, {w} words, {n} a number, {b} a speed, {t} a track, {s} how
// something is to sound.
// "@open" is a list of words from MACROS. Fillers are read past. "+" in front
// makes a cue count for more, "-" for less.

/** What a sound is described with; the exact reading is SaySound's. */
private val SOUNDS: Set<String> by lazy { (MACROS.getValue("mood").split('|') + "reverb echo delay distortion eq compressor compression chorus phaser flanger air bass treble mud warmth grit space filter pitch pitched octave hz khz db slapback plate stereo tape vinyl tube horror whisper choir harmony sparkle presence spooky tunnel room water metallic alien monster chipmunk".split(' ')).flatMap { it.split('_') }.toSet() - setOf("old", "away", "out", "far", "big", "school") }

internal class Match(val score: Float, val slot: String, val covered: Int)

private sealed class El
private class Lit(val any: List<List<String>>, val may: Boolean) : El()
private class Gap(val most: Int) : El()
private class Slot(val kind: Char) : El()
private object Head : El()
private object Tail : El()

/** Words so common that finding them says little. */
private val WEAK = ("my your the a an this that it me i you is are do does did to on in of for with and what how who where when why can not no up out off all some any go going open show see want let make have get give put new song songs music thing something need take back one here there them now be like").split(' ').toSet()

/** Words for places and things in the app: whoever is called that is seldom meant. */
private val THINGS = ("song songs music track tracks beat beats page profile people everybody everyone anybody anyone somebody someone nobody mixer mic input effects lyrics takes recording playlists playlist featured charts settings messages chat chats notifications inbox stuff things thing unfinished legal licenses license notes station radio " +
    "rappers rapper artists artist reverb pads keys piano drums timeline waves waveforms export mastering mix studio daw door projects project sessions crew crews clique battles battle contest contests judges judge credits account password version feedback stats followers fans numbers most played new other last main screen legal source tune tempo metronome picture videos video lol please anything something everything stuff melody this that it these those problem bug app here there hot top reviews voice vocals verse hook feed home menu help list layers layer versions version plugins plugin contest plan plans membership premium levels level part card screen phone account").split(' ').toSet()
private val ENDS_NAME = setOf("and", "that", "if", "because", "saying", "ask", "say", "tell", "but", "for", "keeps", "keep", "he", "she", "they")
private val NOT_IN_NAMES = setOf("i", "are", "at", "from", "who", "where", "all", "some", "then", "and", "they", "he", "she", "you", "them", "get", "make", "see", "about", "in", "let", "need", "new", "sound", "can", "cant", "that", "what", "how", "but", "so", "because", "if", "when", "want", "is", "not", "do", "on", "for", "up", "did", "have", "it", "was", "just", "like")

internal class Cue(text: String, macros: Map<String, String>) {
    private val bonus = when (text.first()) { '+' -> 0.6f; '-' -> -0.4f; else -> 0f }
    private val els: List<El> = text.trimStart('+', '-').split(' ').filter { it.isNotEmpty() }.map { e ->
        when {
            e == "^" -> Head
            e == "$" -> Tail
            e == "*" -> Gap(4)
            e == "**" -> Gap(12)
            e.startsWith("{") -> Slot(e[1])
            else -> {
                val may = e.endsWith("?")
                val any = e.removeSuffix("?").split('|').flatMap { x -> if (x.startsWith("@")) (macros[x.drop(1)] ?: error("No @${x.drop(1)}")).split('|') else listOf(x) }
                Lit(any.map { it.split('_') }, may)
            }
        }
    }

    val words: List<String> get() = els.filterIsInstance<Lit>().flatMap { it.any }.flatten()
    private val needed: List<List<List<String>>> = els.filterIsInstance<Lit>().filter { !it.may }.map { it.any }

    fun match(ts: List<Tok>, has: Set<String>, line: String, tracks: Set<String>): Match? {
        if (needed.any { any -> any.none { ph -> ph.all { it in has } } }) return null
        var best: Match? = null
        val content = ts.count { !it.filler }
        fun done(s: Float, slot: String, covered: Int) {
            val left = (content - covered).coerceAtLeast(0)
            val all = s + bonus - minOf(left * 0.22f, 1.3f) + if (left == 0) 0.3f else 0f
            if (best == null || all > best!!.score) best = Match(all, slot, covered)
        }
        fun raw(a: Int, b: Int): String = line.substring(ts[a].from, ts[b - 1].to)
        fun go(e: Int, at: Int, s: Float, slot: String, covered: Int, started: Boolean) {
            if (e == els.size) return done(s, slot, covered)
            when (val el = els[e]) {
                Head -> { var j = 0; go(e + 1, 0, s, slot, covered, true); while (j < ts.size && ts[j].filler) { j++; go(e + 1, j, s, slot, covered, true) } }
                Tail -> if ((at until ts.size).all { ts[it].filler }) go(e + 1, ts.size, s + 0.3f, slot, covered, true)
                is Gap -> { var n = 0; var j = at; go(e + 1, j, s, slot, covered, true); while (j < ts.size && n < el.most) { if (!ts[j].filler) n++; j++; go(e + 1, j, s - 0.08f * n, slot, covered, true) } }
                is Slot -> slots(el.kind, ts, at, tracks, e + 1 == els.size || (e + 2 == els.size && els[e + 1] === Tail)) { from, to, what, w -> go(e + 1, to, s + w, if (slot.isEmpty()) (what ?: raw(from, to)) else slot + " " + (what ?: raw(from, to)), covered + (from until to).count { !ts[it].filler }, true) }
                is Lit -> {
                    if (el.may) go(e + 1, at, s, slot, covered, started)
                    var j = at
                    while (j < ts.size) {
                        for (ph in el.any) if (j + ph.size <= ts.size && ph.indices.all { ts[j + it].w == ph[it] }) {
                            var w = 0f; var c = 0
                            for (x in ph.indices) { w += if (ph[x] in WEAK) 0.35f else if (ts[j + x].fixed) 0.95f else 1f; if (!ts[j + x].filler) c++ }
                            go(e + 1, j + ph.size, s + w, slot, covered + c, true)
                        }
                        // The first one can stand anywhere; after it only fillers are read past.
                        if (started && !ts[j].filler) break
                        j++
                    }
                }
            }
        }
        go(0, 0, 0f, "", 0, false)
        return best
    }

    private inline fun slots(kind: Char, ts: List<Tok>, at: Int, tracks: Set<String>, last: Boolean, use: (Int, Int, String?, Float) -> Unit) {
        val ws = ts.map { it.w }
        when (kind) {
            'b' -> { var j = at; while (j < ts.size) { val n = numberAt(ws, j); if (n != null) { if (n.first in 30f..300f) use(j, j + n.second, n.first.let { if (it % 1f == 0f) it.toInt().toString() else ((it * 10).toInt() / 10f).toString() }, 0.9f); break }; if (!ts[j].filler) break; j++ } }
            'n' -> { var j = at; while (j < ts.size) { val n = numberAt(ws, j); if (n != null) { use(j, j + n.second, n.first.let { if (it % 1f == 0f) it.toInt().toString() else ((it * 10).toInt() / 10f).toString() }, 0.8f); break }; if (!ts[j].filler) break; j++ } }
            't' -> { var j = at; while (j < ts.size) { if (ws[j] in tracks || ws[j].startsWith("track_")) { use(j, j + 1, ws[j].replace('_', ' '), 0.9f); break }; if (!ts[j].filler) break; j++ } }
            else -> {
                var a = at
                while (a < ts.size && ws[a] in LEADING) a++
                if (kind == 's') { if (a < ts.size && last && (a until ts.size).any { ws[it] in SOUNDS }) use(a, ts.size, null, 0.7f) }
                else if (a < ts.size) for (n in 1..minOf(if (last) 60 else if (kind == 'p') 5 else 9, ts.size - a)) if (!last || a + n == ts.size) {
                    // A name is short, and seldom the name of a screen.
                    var w = if (kind == 'p') 0.5f else 0.4f
                    if (kind == 'p') { for (x in a until a + n) if (ws[x] in THINGS) w -= 0.9f else if (ws[x] in NOT_IN_NAMES) w -= if (x == a || ws[x] in ENDS_NAME) 0.8f else 0.35f; if (n > 3) w -= 0.25f * (n - 3) }
                    else if ((a until a + n).all { ws[it] in THINGS || ts[it].filler }) w -= 0.9f
                    use(a, a + n, null, w)
                }
            }
        }
    }

    companion object { private val LEADING = setOf("the", "a", "to", "um", "uh", "like", "yo", "with", "some", "called", "named", "about", "for", "my", "that", "this", "it", "dude", "song", "me", "songs", "of", "artist", "rapper", "homie", "boy", "girl") }
}
