package org.paw.app.barvis

// How things are done in Deivox, in a few plain sentences each. Barvis says
// only what stands here, so it can't make anything up. What is between “ and ”
// is written on the screen just so: HowToTest looks for every one of them in
// the app's screens and fails when a button was renamed and this wasn't.
//
// A longer guide can hang on the same names: give it a page per topic, and
// let the answer open it (see docs/barvis.md, "Where the words come from").

/** [act] is what the button under the answer does. A cue that starts with "!" is a problem somebody has, asked or not. */
enum class HowTo(val title: String, val answer: String, val act: Act?, vararg val cues: String) {
    RecordSong(
        "Record a song", "Tap the big + and then “Record”. Your song opens with a track for your voice. Tap the red button, wait for the count and go. Tap it again to stop. Nothing recorded? Allow the microphone, and check that a voice track is chosen.", Act.NewSong,
        "record|make|start|do|recording|begin|sing a|my|first|the? song|vocals|voice|verse|music|track|recording|something|rap", "+where|how do|to|can? i|you|we? even? start", "use|work this|the|it? app|thing|studio|daw?", "^ how|where * record $", "!nothing|not|wont|doesnt * records|recording|record", "!never used|recorded|done|made", "!press|hit|pressed|tap * nothing|not", "get started|going", "new|beginner|newbie|noob",
    ),
    AddBeat(
        "Record over a beat you have", "Open your song and tap “+ Add beat”, then pick the file on your phone: MP3, WAV and M4A all work. Its speed is found for you. For stems or a single track, tap the + under the tracks and “Import”. No beat yet? The + menu has “Find a beat”, and “Make a beat” makes you one.", Act.AddBeat,
        "+get|put|add|import|bring|load|use|find|upload|drop|place|insert|open|download a|my|the|own|his|this|that|in|own? beat|beats|mp3|instrumental|track|file from|on|in|into|to|behind|under|here|off|onto|for?", "import", "record|rap|sing over|on|to|with a|my|the? beat|instrumental", "beat from youtube", "!beat * not|wont|dont|cant * show|load|import|work|open", "youtube", "+put|get|have * beat behind|under|with|over my|the? voice|vocals|me|it", "!+bought|downloaded|got|have a|my|the|this? beat * get|here|in|into|use", "+mp3|wav|file|format * beat",
    ),
    Latency(
        "Your voice is late or off beat", "Open “Song settings” and tap “Test timing” with the volume up. Deivox measures the delay and moves new takes by it. Bluetooth headphones always lag, so record with wired ones. A take that is off already can be moved: tap it, then “Shift”.", Act.Input,
        "!+vocals|voice|recording|take|takes|it|i|me|everything|audio|verse|my * late|behind|delayed|delay|off|early|ahead|lag|lagging|lags|offbeat|sync|synced|out_of_sync|line * beat|time|sync|music|back|me|on|up?", "!+off|behind|ahead_of|not_on|out_of|after beat|time|sync|timing|rhythm|tempo", "!+latency|lag|delay|sync|offbeat", "!+does|not|wont|doesnt line|lining|match|matching up? * beat|music?", "timing test", "!come|comes|coming in late|early|after",
    ),
    Autotune(
        "Tune your voice", "Choose your voice track and tap “Tune”, then switch “Pitch correction” on. “Find key” sets the key from your beat. “Speed” is how hard it pulls: slow sounds natural, fast gives the robot sound. The take itself stays as you sang it.", Act.Tune,
        "+use|get|turn|work|add|does|do|make|set|apply|put|where|on|have * autotune|tune|tuned|tpain|travis|pitch", "!+autotune|tune|tuning * robot|robotic|weird|bad|chill|natural|strong|hard|subtle|less|wrong|crazy|not|nothing", "autotune", "sing in tune|key", "!out_of|off tune|key|pitch", "travis|future|robot|tpain * voice|sound|tune|type", "!+travis|future|tpain|robot|cher * tune|type|sound|voice|effects",
    ),
    FindKey(
        "Find the key", "Tap “Tune” on your voice track, then “Find key”. Deivox listens to the beat and sets the key. You can also pick the key and scale there yourself.", Act.Tune,
        "+what|which|find|know|tell|detect|figure|get|see|out * key|scale", "!+key|scale * wrong|right|beat|song|in", "!+wrong|right key|notes|note|scale", "key of|is|in", "+know|no|find|tell|see * scale|key",
    ),
    Effects(
        "Use effects", "Choose the track and tap “Effects”. Start with one of the “Vocal presets”, or tap “Add effect” for a single one like reverb or echo. Each has knobs, a switch, and “Remove”. Tap the number of a knob to type it. “Compare dry” lets you hear it without.", Act.Effects,
        "+add|use|put|get|remove|take|change|apply|turn|does|do|is|work|mean|make|find|where * effects|reverb|echo|delay|compressor|compression|eq|equalizer|limiter|distortion|chorus|presets|preset|gate|deesser|plugins|filter", "effects|reverb|compressor|eq|echo|presets", "sound|voice|vocals like|professional|pro|better|good",
    ),
    SaySound(
        "Describe a sound", "In “Effects”, tap “Say it” and type what you want, like “Dark and wide” or “Cut 300 Hz by 3 dB”. Deivox builds the effects, tells you what it understood, and you can change every part after.", Act.SaySound,
        "+type|describe|say|tell|write|words * sound|voice|vocals|effects|want", "+say it|sound", "+what|which|kind words|phrases|things * use|say|type|understand", "just describe|type|say", "words * effects|sound|vocals", "-words * sound",
    ),
    Mix(
        "Mix your song", "Open the mixer and tap “Mix for me”. It listens to every track, moves the levels and says why, and nothing is kept until you tap “Keep it”. You can type wishes there too, like “Voice up”. To do it by hand, use the faders.", Act.MixForMe,
        "+mix|mixing|mixed|balance|blend", "!+muddy|messy|unbalanced|crowded|cluttered", "!+voice|vocals|beat * sit|sits|sitting|fit|fits|blend|top|separate * beat|mix|it|in?", "!+everything|song|it * bad|muddy|together|messy|amateur|cheap|good|professional", "levels|volumes right|sound|even", "!+sounds|sound|it|everything muddy|bad|messy|off|crowded", "!+hear * words|voice|vocals over|under music|beat", "+how * balance|mix|blend",
    ),
    Master(
        "Master your song", "Mastering is the last step: it makes the finished mix loud and even, like released songs. Open the ⋮ menu and tap “Mastering”, listen, pick how strong, then “Apply”. Mix first.", Act.Mastering,
        "+master|mastering|mastered", "!+song|track|it|mine|export|music|mix * quiet|quieter|loud|louder|low * than|compared|like|other|real|spotify|songs|radio|everybody|enough|professional", "how loud", "loud|louder * release|put|spotify|radio|songs", "!+how|why loud|quiet * finished|song|track|release|be", "!+what|does * mastering|master mean|is|do",
    ),
    Export(
        "Save your finished song", "Tap the share button at the top of your song and pick a format: WAV, M4A, or stems. When it's ready you can post it on Deivox or send it to any app, and “Files” or “Drive” there keeps it on your phone.", Act.Export,
        "+save|export|download|get|bounce|send|render * song|track|it|this|file|mp3|wav|wave|phone|music|computer|recording", "+export|bounce|render|mp3|wav|stems", "+where * song|file|it|saved|export|exported|save|saved|go|went", "!+can_not|cant|not|where find|see my|the|saved|exported? file|export|song|mp3", "finished song|track", "+where|what * file|song go|goes|saved|save|end_up",
    ),
    Post(
        "Post a song", "Tap the big + and then “Post a song”. Pick a mix from the studio or any audio file on your phone, also from another app like FL Studio. Give it a name and tap “Post it”. It goes to Recent, and ten judges hear it.", Act.PostSong,
        "+post|upload|publish|release|share|put|drop|uploading|posting * song|track|music|it|page|songs|file|here|feed|made|fl|people", "!+song|upload|post * wont|not|stuck|fail|failed|failing|doesnt", "upload|post", "people|others|everyone hear|listen my?",
    ),
    Lyrics(
        "Write and read lyrics", "The “Lyrics” tab at the top of a song holds your words. Write or paste them there, and “Edit” opens them again. They stay on the screen while you record, and “A+” makes them bigger. Under “Time lines” you mark where each line begins, and under “Line by line” you record one at a time.", Act.Lyrics,
        "+lyrics", "+write|see|read|put|type|add|look|have my|the|down? words|lyrics|verse|bars|rhymes|text", "words * screen|while|recording|scroll", "teleprompter|notepad|scroll", "+save|keep|store my|the? lyrics|rhymes|words|bars|verse", "+write|type * rhymes|lyrics|words|bars",
    ),
    Tempo(
        "Set the tempo", "Open “Song settings” and set “Tempo” with the dial, or use “Tap tempo” and tap along. When you add a beat, Deivox finds its speed and offers it. Your recordings don't change with it.", Act.SetTempo,
        "+tempo|bpm|speed", "!+metronome|click * match|beat|off|wrong|line|not|fast|slow", "how fast|slow", "beat|song|track|it * faster|slower", "!+metronome|click|tempo|bpm|speed * match|line|wrong|off|sync", "+how|find|know|tell|figure * fast * beat|song|track|it|this", "+fast is|are|my? beat|song",
    ),
    CountIn(
        "Get a count before recording", "Open “Song settings” and set “Count-in” to 1 or 2 bars. The clicks count you in, then recording starts.", Act.CountIn,
        "+countin|countdown", "+count * 1|one|first|before|me|bars|bar|beats|four", "!+starts|start|record|recording|begins|goes|live * before|early|soon|fast|immediately|ready|quick", "+bars|seconds|time|second|moment|beat * before|ready * record|recording|starts|mic|start", "one two three",
    ),
    Drums(
        "Make drums", "In a song, tap the + under the tracks and “Drums”. Tap steps in the grid, or play the pads: press play and tap along, and it all joins the beat. “Tidy” moves your taps onto the grid. “Place at bar” puts the pattern in the song.", Act.Pads,
        "+drums|drum|kick|kicks|snare|snares|hats|pads|pad|grid|steps|pattern|patterns|kit|clap|rolls|roll", "!+taps|tap|drums|pads * off|line|late|sloppy|timing|nothing", "own drums|pattern|kit|sounds", "beat myself|by_hand|manually|own|by_myself",
    ),
    Instrument(
        "Play an instrument", "In a song, tap the + under the tracks, then “Instrument”, and pick a sound. Play the keys, or tap “Notes” and draw the notes by hand. Press Record to keep what you play, or just play and keep it after.", Act.Keys,
        "+play|add|use|get|put|find|record|have * piano|instrument|instruments|keys|synth|guitar|bass|melody|strings|808|chords", "+draw|write|place|put|edit|enter|delete|move|change * notes|note|melody|chords|midi", "!+synth|keys|piano|instrument|keyboard * no|not|nothing|sound|silent|wont", "notes|midi|chords|melody|soundfont|sf2|piano|keyboard", "+change|switch|swap|different the|my|to? piano|instrument|sound|synth|keys",
    ),
    MakeBeat(
        "Have a beat made", "Tap the big + and then “Make a beat”. Pick a style and listen. “Another” gives you a new one, “New drums” and “New melody” change one part, and “Open in the studio” makes it a song you can record on.", Act.MakeBeat,
        "+make|create|generate|get|making|produce|build * beat|beats", "beat maker|generator", "+change|edit|different|not * beat * made|make|like|it", "app|it|this|you make|generate beats|beat", "+who|own|owns|rights|mine * beat * made|app", "+own|owns|use|rights|sell * beat * app|made|deivox",
    ),
    MoreTracks(
        "Doubles, ad-libs and more voices", "Tap the + under the tracks and “Voice” for another voice track and choose it before you record. The first take stays where it is, and both play together. A vocal session has tracks for doubles and ad-libs already.", Act.AddTrack,
        "+adlibs|doubles|double|harmony|harmonies|backing|background|stack|layer|layers|overdub|dub|dubs", "+second|another|more|two|new|other|extra|different|separate voice|track|tracks|vocals|layer|person|part|singer", "+record|add|sing|rap|put * without|over|same|top|again * erasing|erase|deleting|losing|first|voice|vocals|verse|time", "thick|thicker vocals|voice", "two people|voices|tracks", "+how|do|make|record|add|get * doubles|double|adlibs|harmonies|harmony|stacks|thick|thicker", "+sounds|sound|like * two|three|many|more|same|several people|person|voices|times * rap|rapping|singing|once|sing?", "where * adlibs|doubles",
    ),
    EditClip(
        "Cut, move and fade", "Tap a recording on the timeline and its tools appear below: “Split” cuts at the line, “Fade” softens the ends, “Shift” moves it a little, “Volume” sets its level. Drag it to move it, and drag its edges to trim. Behind the three dots, “Chop” finds the pauses, hits or beats for you, and “Even out” the parts that stick out. Undo takes back every step.", Act.Tracks,
        "+cut|trim|split|chop|crop|shorten|slice|remove|delete|fade|fades|move|drag|slide|nudge|copy|paste|duplicate|reverse|stretch|shift * clip|verse|part|silence|silents|start|end|ending|beginning|take|recording|audio|out|section|over|vocals|little|piece|bit|middle|breath|breaths|gap|space|hook", "+fade|trim|split|crop", "edit|editing", "dead_air|silence|gap", "+long|cut|chop|remove|trim silence|part|gap|bit|off * front|start|end|beginning|off?", "+end|ending|start|song * fade|fades|out",
    ),
    Undo(
        "Undo", "Tap Undo, the arrow at the bottom of a song. It takes back one step at a time, as many as you like, and Redo beside it brings them back. Takes are kept even then.", Act.Undo,
        "+undo|redo", "+go|take|reverse|get|change|bring back|more_than_one|it_back", "+mess|messed|mistake|screwed|wrong * up|something|back|fix?", "previous version|step", "+where|how undo|redo",
    ),
    RestoreTake(
        "Get a deleted take back", "Open “Takes” in the ⋮ menu of the song. Deleted recordings are kept for 7 days, and “Restore” brings them back. If you only took it off the timeline, it is still in the list: tap “Add to”, or undo.", Act.Takes,
        "+deleted|erased|lost|removed|delete|erase|trashed|gone|disappeared|vanished|missing * take|takes|recording|one|verse|vocals|it|song|back|accident", "+get|bring|recover|restore|find * back|deleted|lost|old * take|recording|verse|it|vocals|one?", "+recover|restore|trash|recycle|bin", "where * deleted|lost|old", "!+accidentally|accident|mistake deleted|erased|delete|removed?", "!+my take|recording|vocals|verse|recording is? gone|disappeared|missing|lost", "!+deleted|erased|removed|lost * accident|accidentally|wrong|back|gone|best|take|verse|recording",
    ),
    Loop(
        "Loop a part", "On the timeline, hold and drag over the ruler to mark the part, and the loop button by it switches it on or off. Playback goes round without a gap. Recording always runs straight on.", Act.Loop,
        "+loop|loops|looping", "+repeat|repeats|repeating", "+keep|keeps going|playing|goin|starting|jumping back|same|over|again|the_same|to", "over and? over", "+loop|repeat only|just|a|the|one|this? part|chorus|hook|verse|section|bars|corus",
    ),
    Retake(
        "Do a line again", "Tap “Retake”, then “Record again”, to do the last take over from where it began. To fix one line, go just before it, record it again and stop: the new take covers the old one only there. The old one is kept under “Takes under this”.", Act.Retake,
        "+redo|rerecord|re_record|retake|punch", "+record|do|fix|change|sing * again|over|one|just * line|verse|part|word|take|it|song|old", "+one|single|just|that line|word|part|bar", "+again|over|new * erase|delete|lose|replace|keep old|first|original?", "messed up * line|word|part|verse", "+redo|fix|record * verse|line|part|take|bar without|just|only|again * starting|song|whole|over?",
    ),
    MuteSolo(
        "Hear one track, or silence it", "Choose the track. “M” silences it and “S” plays only it. Tap again to go back. Nothing is deleted.", Act.Solo,
        "+mute|solo|silence|isolate|unmute|muted", "+hear|play|listen just|only|one|single one|track|voice|vocals|drums|beat|it", "+turn|shut|switch|take one|a|the track|beat|voice|vocals|drums off|out|up", "+m|s|letters|buttons * tracks|track|mean|for|do", "without deleting", "+hear|listen|play only|just|one|single * track|one|thing|voice|beat", "+what|mean * m|s", "+m and? s",
    ),
    Volume(
        "Change how loud a track is", "Open the mixer and move the track's fader, or choose the track and use “Volume” on its page. Double tap a fader to put it back. One recording alone has its own “Volume” when you tap it.", Act.Mixer,
        "+volume|loudness|level|levels|louder|quieter|loud|quiet", "+turn|bring * up|down", "!+beat|music|instrumental|drums|voice|vocals|voice * too|way|so|is|louder|loud|quiet|low|drowning|over|overpowering|covering * me|voice|than|loud|quiet|low|vocals|out?",
    ),
    Bluetooth(
        "Bluetooth headphones", "You can listen on Bluetooth, but it lags, so your voice lands late and hearing yourself feels wrong. Phones also switch to a poorer sound when a Bluetooth microphone is on. Record with wired headphones and the phone's own mic.", Act.Input,
        "!+bluetooth|wireless", "!+headphones * delay|lag|late|terrible|bad|awful|weird|record|recording|use|work|wired|quality|muffled", "!+wired|airpod|beats headphones",
    ),
    UsbMic(
        "Use a USB mic or interface", "Plug it in with a USB-C cable or adapter and Deivox lists it. Open the voice track's “Track” page and choose it under “Input”, input 1 or 2. An XLR mic needs an interface in between.", Act.Input,
        "+usb|interface|focusrite|scarlett|xlr|audio_interface|external|condenser|usbc|usb_c|m_track|rode|shure|behringer|presonus|real_mic|plug_in|preamp", "+plug|connect|connected|plugged|hook|use|using|add|attach * mic|interface|mixer|headset", "+real|good|better|studio|other|different|own|professional mic", "still using phone|phone_mic|the_phone", "!+focusrite|scarlett|interface|usb|xlr|behringer",
    ),
    MicQuiet(
        "Your voice records too quietly", "Raise “Mic boost”: it is on the voice track's “Track” page and in “Song settings”. Get closer to the mic too, about a hand away. A take that is quiet already can be raised with “Normalize”: tap it, then “Volume”.", Act.Input,
        "!+mic|recording|recordings|voice|vocals|i|me * low|quiet|barely|faint|soft|weak|yell|scream|close|hear * record|recording|pick|picks|up|mic|there?", "!+barely|hardly|not pick|picks|picking|hear|hears up? me|my|voice?", "+boost|raise|increase|turn_up|louder mic|gain|input|microphone", "!+yell|scream|shout * mic|pick|hear|me|it", "gain",
    ),
    Noise(
        "Get rid of noise", "Tap the recording, open its sound tools and switch “Clean noise” on: it takes out steady noise like a fan or hiss. A small room with soft things in it, and the phone close to you, helps more than any effect against echo.", Act.Tracks,
        "!+noise|hiss|hissing|fan|hum|buzz|buzzing|static|background|crackle|crackling|popping|echoey|room|wind|ac|air_conditioner|clicks|pops", "!+clean|clear|remove|rid|stop|reduce * recording|audio|noise|vocals|sound|voice|up", "!+sounds|sound|sounding like|in|bad|terrible * bathroom|cave|tunnel|room|tin|can|echo", "!recording|audio|voice|vocals|mic sounds|sound * bad|terrible|trash|dirty|muffled|scratchy", "!+shhh|shh|shhhh|hiss|static|fan|dog|traffic|neighbors|neighbor|street|kids|hum", "!+sound|noise behind|in|on|under my|the? voice|vocals|recording",
    ),
    HearBeatInTake(
        "The beat got into your recording", "That happens when the beat plays out loud while you record. Wear headphones next time. For this take, tap it and use “Remove the beat”: Deivox knows the beat and takes it out. The recording itself is kept.", Act.Tracks,
        "!+beat|music|instrumental|track|song * in|into|through|on|bleeding|leaking|picking|bleed|behind|under * my|the? mic|vocals|recording|take|voice|verse", "!+bleed|bleeding|leak|leaking|bleeds|leaks", "!+keep|stop|get music|beat|instrumental * out|from|off * mic|recording|vocals|take|voice", "!+hear * beat|music * vocals|voice|recording|take|solo|muted|mute", "!+mute|muted beat * still",
    ),
    HearYourself(
        "Hear yourself while recording", "Plug in wired headphones, then tap “Hear me” in the row above Record. Tap it again to switch it off. If you hear yourself twice, your mic or interface plays you back as well: switch one of the two off.", Act.Monitor,
        "!+hear|hearing|here myself|my_own_voice|own_voice|my_voice|me|myself_twice|my_vocals * while|when|headphones|record|recording|twice|echo|sing|singing|rap|ears|delay|not|delayed?", "+monitor|monitoring", "!+voice|vocals * headphones|ears|headset", "!+hear * twice|double|echo|two_times",
    ),
    ProjectFile(
        "Send or move a whole project", "In the song list tap ⋮ on the song and then “Share as a project file”. It holds every track, take, effect and the lyrics. The other phone opens it with “Open a project file” under “New song”. The website opens it too.", Act.Studio,
        "+project|session|whole|entire|all|everything|unfinished|multitrack|tracks * send|move|share|transfer|open|phone|export|engineer|producer|friend|computer|copy|backup|back_up", "+send|move|share|transfer|open|give|export|copy|backup|back_up|import|get|put * project|projects|session|sessions|tracks|unfinished|unmixed|entire|whole", "+new|other|another|different|old|friends phone|device|tablet", "+backup|back_up", "project file",
    ),
    Judging(
        "How judging works", "You hear a song with no name on it and rate the bars, the delivery and the impression, and write what helps. Nobody learns who judged them. New songs go first, to ten judges each. Words that name a part of the song and say what to change or keep earn a credit, or a listen for a song of yours.", Act.Judge,
        "+judging|judge|judges|judged|rating|ratings|rate|rated|score|scores|scored|graded|grade|anonymous * work|works|know|see|who|decide|decides|mean|low|high|many|long|me|it|fair", "+who|how * judges|judge|decides|scores|rates|gave|rated|score|rating", "+know * me|who * rated|judged|rate", "!+low|bad|unfair score|rating|grade", "judging", "what bars|delivery|impression mean|means|is", "+what|how * write|say|do|judge when|if * judge|judging|rate", "+suppose|supposed|should write|say|do * judge|judging",
    ),
    JudgeRank(
        "Your rank as a judge", "Your rank comes from what you write, how well you hear and what artists say about your feedback. It goes from “New judge” to “Golden ear” and shows after ten ratings. Harsh is fine. Insults and copied words take it down. Artists see the rank beside your words, never your name.", Act.Judge,
        "+rank|ranking|level|ear|ears * judge|judging|judges|golden|sharp|shaky|mean|go|up|down|raise|get", "+who|can|does|do * see|sees|know|knows * rank|ranking", "+what|how|why|makes * rank|ranking * go|goes|going|went|move|up|down|higher|lower", "+golden|sharp|shaky|fair|good ear|ears", "!+rank|ranking * low|down|dropped|bad|wrong|unfair|shaky", "!+why|how|come * no|not|dont|didnt|zero credit|credits * judge|judged|judging|rating|feedback|comment|wrote", "+better|good|best|top judge|judging", "+new judge * mean|why|say|says|long",
    ),
    EarnCredits(
        "Earn credits", "Judge songs: words that name a part of the song and say what to change or keep are a credit. Check in every day and finish the week's tasks in “Your career”, win contests and battles, or bring a friend. When artists mark your words as helpful, that's one more.", Act.Career,
        "+get|earn|make|more|free|find|collect|win|gain|receive * credits|credit|points|coins", "!+no|out|out_of|ran|zero|without|need|broke|low * credits|points", "credits free|fast|quick", "+get|earn|paid|reward|anything for judging|judge|rating",
    ),
    UseCredits(
        "What credits are for", "Credits get your songs heard: more judges for a song, or a day in Hot when your free send is used. They also pay for days of membership. They never buy a rating, a win or a place in the charts.", Act.Career,
        "+what|how|where|can * credits|points|credit|coins * do|for|buy|use|spend|work|good|mean|get|are|worth", "+spend|use|buy * credits|points|credit", "+credits|points for|do|mean|worth|good|work", "what is|are credits", "+credits|points|credit saved|got|have * what|do|for|use",
    ),
    Hot(
        "Get into Hot", "Hot is the first list in the feed. Every artist has one free send a week: open your song and tap “Send to Hot”. It gets fresh places near the top for a day. After that a boost costs credits and is marked as one.", Act.SendToHot,
        "+hot * get|page|work|works|on|in|song|songs|list|send|mean", "+get|be|send|songs|song|go|land * hot|front_page|top|popular|trending|noticed", "!+why|how * top|first|up_there * mine|my|not|song|isnt|aint", "+cost|much|price|pay * push|boost|promote|send", "+promote|boost|push", "!nobody|noone|no_one * listens|listening|hears|sees|plays",
    ),
    MoreJudges(
        "Get more judges", "Ten judges hear every new song by itself, within about three days. For more, open your song's ⋮ menu and tap “Get more judges”. A judge session promises a number of them, or gives credits back. When you judge others, yours gets heard as well.", Act.Judge,
        "!+more|enough|no|only|few|nobody|noone|no_one|none|any|one|two|zero|not * judges|judged|judge|rated|rate|ears|feedback|reviews|review|ratings|heard", "+get|want|need more|faster? judges|ratings|feedback|reviews|ears|reviewed|judged|rated", "!+waiting|waited|days|week|long|still|yet|ages * judged|rated|rate|judge|judges|feedback|reviews|nobody|review", "when * judged|rated|reviewed|feedback|judges",
    ),
    Battles(
        "How battles work", "Two verses, and the crowd votes. Start one with “Start a battle”: call someone out by name or leave it open to anyone. They have three days to answer. Voting opens when both are in, and only people who heard both sides can vote.", Act.Battles,
        "+battle|battles|battling|fade * work|works|win|wins|winner|start|do|vote|votes|decide|long|lose|other|rules|happens|pick|picks|against|same|someone|judged", "+who|how|what * wins|winner|decides|votes|happens * battle|battles", "+other|guy|he|they|she|opponent|nobody * never|not|doesnt|dont|drops|quit * verse|answer|answers|respond|show|back|drops", "battle|battles", "vote|voting", "call|challenge somebody|someone", "+battle * who|what|picks|wins|winner|happens",
    ),
    Contests(
        "How contests work", "Open “Contests” in Discover. Each says what to do, what you win and until when. Record on its beat or enter a finished song, once. When it closes, judges rate the entries, and the best get credits and crowns.", Act.Contests,
        "+contest|contests|competition|competitions|challenge|challenges|tournament", "enter|join|submit * contest|competition", "+win|prize|prizes|winner|winners * contest|competition|get|if", "beat of the? day",
    ),
    Crews(
        "How crews work", "A crew is your group on Deivox, with a page, a chat and a place in the weekly crew clash. Open “Crews” to find one, join with a code or start your own. To let people in or leave, open the crew's page and its menu.", Act.Crews,
        "+crew|crews|clan|squad|clique", "join|leave|start|make|kick|invite|add|get|quit|friends|members * crew|crews|squad|clan|group", "crew clash|chat|code|leader", "+get|add|bring|invite|let|put * in|into|to my|the|our? crew|clique|squad",
    ),
    Collab(
        "Make a song with someone", "Tap the big + and “Work on a song together”, and say who. When they're in, you pass the song back and forth: each puts in a beat, a stem or a take, then “Pass it over”. For a song that is done already, use “Collaborators” when you post it.", Act.NewCollab,
        "+collab|collaborate|collabs|collaborating|collaboration|feature|features|feat", "+work|make|do|record|song|songs|music|write * with|together * someone|somebody|friend|people|other|others|boy|artist|far|away|together|guy", "+friend|friends|somebody|someone|buddy|homie|people|two|we|partner|both|guy|he|she * add|work|record|put|sing|do|verse|part * song|track|verse|same|together|my|mine|it", "+cousin|friend|homie|brother|sister|partner|somebody|someone|producer|he|she * lay|add|put|record|do|sing|write * verse|part|hook|vocals|track|song",
    ),
    Collaborators(
        "Put people on a song", "Post the song, or open one that is up and tap “Edit” in its ⋮ menu. Under “Collaborators”, type a name and pick them. They're asked first, and with their yes the song is on their page too. Someone who isn't on Deivox yet goes on as a name.", Act.Me,
        "+tag|tagging|tagged|collaborators|collaborator", "+tag|credit|add|put|list|name * someone|somebody|friend|artist|people|him|her|them|feature|featured|features|producer|guy|homie|both|name|names * on|in|to song|track|post|it|page|joint", "+credit|name|names * song|track|joint|on", "+credit|tag|shout_out|shoutout my|the|a|his|her? producer|beatmaker|engineer|feature|friend|homie|artist|cousin|brother|singer|writer", "+add|put|tag * somebody|someone|him|her|them|people|name * after|later|already|posted|hook|verse", "+put|add|get|show|have song|track|it * his|her|their|both page|pages|profile", "!+he|she|they|friend|feature * not|isnt|missing|never * on|tagged|listed|credited song|track|it?", "+who|people * is|are|was on|featured song|track|it|the?", "+feature|features|featured|feat * name|show|list|listed|credit|credited|title",
    ),
    Message(
        "Message someone", "Open their page and tap “Message”, or go to Chats and start one there. A first message to someone who doesn't follow you waits as a request until they say yes. Groups and public chats start from Chats as well.", Act.Chats,
        "+message|messages|text|write|dm|contact|chat|talk|reply|send_a_message|voice_note|voice_message * someone|somebody|people|artist|person|them|him|her|this|to|another|girl|guy|anyone|friend|friends", "!+wont|not|cant|can_not|why * message|messages|write|text|chat|reply", "send * voice|note|message|messages|picture|song", "chats|messages|chat",
    ),
    FindPeople(
        "Find people", "Open Discover and tap the search bar at the top. Type a name or an @handle, only the first letters if you aren't sure how it is spelled. “Artists” shows people only. Not there? They may not be on Deivox yet: send them an invite.", Act.Search,
        "+find|search|look|see|add|locate|discover * friend|friends|people|someone|somebody|rappers|artists|artist|person|users|boy|homies|him|her|singers|producers|city", "!+name|he|she|friend|him|her|boy|them * not|isnt|aint|wont|cant * coming|showing|show|find|there|up|come|appear", "search|follow * someone|people|somebody|friends", "follow",
    ),
    Playlist(
        "Make a playlist", "Open a song's menu and tap “Add to a playlist”, or “New playlist” to start one. You choose whether others can see it.", Act.Playlists,
        "+playlist|playlists", "+save|add|keep|put|like * song|songs|track|it * list|later|favorites|library", "save a song|track", "favorite|favorites|liked",
    ),
    Invite(
        "Invite somebody", "Open “Your career” and scroll to “Bring someone”, then tap “Make an invite”. You get a code to send. When they post their first song, you get credits.", Act.Career,
        "+invite|invites|invitation|invited|referral|refer", "+bring|get|add|tell people|someone|friend|friends|somebody|cousin|homies|others|buddies here|on|app|this|in", "+code|link * for|friend|cousin|someone|join|friends|invite", "friend join|sign_up|signup", "+want|get|bring my|a|some? friends|friend|people|homies|cousin|family * code|here|link|on",
    ),
    EditProfile(
        "Change your page", "Open Me and tap the pencil, or “Edit your page” in Settings. There you change your picture, banner, name, motto, city and links. Your handle, the one with the @, stays.", Act.EditProfile,
        "+change|edit|put|add|set|update|upload|fix * name|picture|page|profile|bio|city|banner|links|link|motto|handle|username|avatar|image", "!+picture|name|profile|banner|handle|username * wont|not|change|changing|upload", "profile picture|page|name", "link|links on|to|in * page|profile", "+change|edit|switch|new my? name|handle|at|username|picture|page",
    ),
    ShareLink(
        "Share a song outside Deivox", "Open your song, tap the share button and then “Send a link”. That makes a page where anyone can hear it, without an account. “Take the link down” closes it again.", Act.Me,
        "+link|links|url * song|songs|send|share|get|page|music|friends|people|track|instagram|bio", "+share|send|show|post|put * song|music|track|it * people|friends|friend|family|mom|instagram|facebook|whatsapp|tiktok|outside|twitter|link|others|somebody", "+without|no|need|dont|not * account|app|sign|signing|signup|login|download|deivox", "+hear|listen * without|account|not", "link", "+send|get|share|have|give * link * song|track|music|it",
    ),
    Password(
        "Lost password", "On the sign-in page tap “I lost my password” and use the recovery code you wrote down when you joined. No code? Ask whoever runs Deivox for a reset code. To change it while signed in, open “Sign-in and safety” in Settings.", Act.Security,
        "!+forgot|forget|forgotten|lost|reset|wrong|remember|change|recover * password|login|code", "!+password", "!+can_not|cant|not|unable login|get_in|log_in|sign_in", "recovery code", "!+locked out", "get back in|into * account|in",
    ),
    TwoStep(
        "Two-step sign-in", "With it on, signing in takes your password and six digits from an authenticator app. Switch it on in Settings, “Sign-in and safety”. Lost that phone? Your recovery code gets you back in.", Act.Security,
        "!+twostep|authenticator|2fa", "+codes|code|digits * phone|login|lost|app|authenticator|sign", "+hack|hacked|hacker|secure|protect|safe|safer|security|protected * account|me|my|it|login", "six digits",
    ),
    Membership(
        "What membership gives", "More free sends to Hot, more space, more songs a day, double credits for checking in, and a gold ring with your own sound wave. You can use credits for membership. Ratings and wins can't be bought, and recording is free for everyone.", Act.Membership,
        "+membership|member|members|gold_ring", "+what|worth|get|benefits|perks|difference * pay|membership|upgrade|paid|plan", "+cancel|stop|end * membership|paying|plan", "upgrade", "gold ring",
    ),
    Notifications(
        "Choose your notifications", "Open Settings and tap “Phone notifications”. Your phone shows a switch for each kind there, so you can keep messages and drop the rest. News is looked for about every 15 minutes, so it isn't instant.", Act.Settings,
        "!+notifications|notified|notify|alerts|alert|pinged|ping|buzzing", "!+never|not|dont * told|know|tell * when|someone|somebody", "+stop|turn|too_many|get|want|mute * notifications|alerts|pings", "!+pinged|notified|notifications * for|only|just|messages|nothing", "!+stop|stops|keeps|keep buzzing|pinging|dinging|bugging|notifying", "!+phone * buzzing|ringing|dinging|pinging",
    ),
    Offline(
        "Without a connection", "The studio works without a connection or an account: recording, beats, effects, mixing and saving are all on your phone. The feed, judging, chats and posting need one. A song you post while offline goes up when you're back.", Act.Studio,
        "+offline|internet|wifi|connection|signal|data|airplane|plane|service|online|network", "+without|no|need|use|uses|eat|eats * wifi|internet|data|signal|connection",
    ),
    Iphone(
        "iPhone and computers", "Deivox is an app for Android and a website for everything else, iPhones, iPads and computers. Both have the same account, songs and studio. Songs in the studio stay on the device they were made on, and a project file moves one over.", null,
        "+iphone|computer|browser|website|tablet|desktop|web|windows|chromebook|samsung|android|apple|app_store|appstore|play_store", "work|use|get|have * on my? iphone|computer|tablet", "!+iphone|android|browser|computer|chromebook|website * use|get|work|app|have|still|on",
    ),
    Free(
        "What it costs", "Recording, your own beats, every effect, exports and saving are free. So is posting, judging and battling. A membership and extra credits are the only things that cost, and nobody needs them to win.", Act.Membership,
        "+free|cost|costs|price|pay|paying|money|catch|pricing|charge|charged|expensive|dollars|paid|bill|payment", "+much|many * cost|is|pay|app|dollars", "hidden fees|catch", "have to pay", "!+gotta|have|need|must pay", "!+catch",
    ),
    DeletePost(
        "Take a posted song down", "Open your song, tap ⋮ and then “Delete”. It goes for everyone, with its plays, likes and comments. The song in your studio stays.", Act.DeletePost,
        "+delete|remove|take|unpost|hide|pull|erase * song|post|track|down|posted|page|it|picture|photo|plays", "+delete|remove|deleted post|posted|song|a_song|my_song * plays|likes|go|page|off|feed|down", "take * down", "+get|getting|take|taking|pull|delete|deleting|remove * down|off", "+not|dont|want * out there|anymore|up",
    ),
    DeleteAccount(
        "Delete your account", "Settings, at the very bottom: “Delete my account”. It deletes your page and everything you posted, for good. Songs in your studio stay on this phone.", Act.DeleteAccount,
        "+delete|close|remove|deactivate|cancel|leave|quit|erase * account|profile|app|deivox", "+account|leave|quit|delete * music|songs|happens|keep|stuff * delete|close|account|gone|leave|my?",
    ),
    BlockReport(
        "Block or report somebody", "Open their page, tap ⋮, then “Block” or “Report”. You won't see or hear each other any more, and they aren't told. A person looks at every report, and never says it was you.", Act.Block,
        "+block|blocked|blocking|unblock|mute * someone|somebody|person|him|her|them|know|tell|see|people|user|guy|he|she|they|do", "+report|reported|reporting * someone|somebody|song|person|user|comment|stole|stolen|people|him|her|them|stealing|thief", "!+stole|stolen|stealing|copied|using * my|song|beat|music|lyrics", "block|report", "!+keeps|creep|harassing|bothering|stalking|weird|threatening * me|my|commenting|messaging|stuff",
    ),
    Who(
        "What Barvis is", "I'm Barvis, the helper in Deivox. Say where you want to go or what you want done, like “Make a beat” or “Mix for me”, or ask how something works. I'm a program on your phone, not a person, and what you type here stays on it. Posting, deleting, messages and credits always wait for your tap.", null,
        "+who|what are|is you|barvis|this_thing|this_assistant|u", "+what|how can|do|could you|barvis|it|this do|help|for|say|ask|tell", "+are|is|you|barvis * real|human|robot|bot|person|ai|chatgpt|jarvis|machine|computer", "^ help|barvis|commands|menu $", "help me", "what do|can i say|ask|tell you?", "your name", "^ what do you do",
    ),
    ;

    val id: String = name.replace(Regex("(?<=[a-z])([A-Z])"), "_$1").lowercase()
}

/** Asked for often enough, and not in the app. Said plainly, with what comes nearest. */
enum class Cannot(val answer: String, val act: Act?, vararg val cues: String) {
    Words("I don't write lyrics. Yours are the point here. I can open a page to write on.", Act.Write, "+write|gimme|give me|my|up|us? a|an|some? {n} about|on|for", "+write|make|give|finish|come_up|think|generate|create|do|spit|drop me|my|us|up|with|a|the|some|second|this|out? {w}? verse|lyrics|bars|hook|rhymes|rhyme|chorus|rap|song|line|punchline|punchlines|bridge|freestyle about|for_me|that|like|over|on|with|for", "+write|finish me|my? a|the|some|second|this? verse|hook|lyrics|rap|bars|song|chorus|bridge|punchlines|rhyme", "+rhymes|rhyme with", "+ghostwrite|ghostwriter|ghost_write", "+give|need me? a|some|better? rhyme|rhymes|punchline|punchlines|metaphor|title|name|topic|ideas|idea|concept for|about|to|song?", "+translate", "+what|something should i? rap|write|sing|talk about?"),
    Impression("I can't make you sound like somebody else, or sing for you. I can build a sound from words, like “dark with a little echo”.", Act.SaySound, "+sound|voice|sing|rap|like|into|vocals * drake|kanye|future|travis|carti|playboi|eminem|jay_z|nicki|cardi|weeknd|juice|uzi|thugger|young_thug|beyonce|rihanna|taylor|celebrity|famous|kendrick|lil_wayne|wayne|snoop|biggie|tupac|2pac|cole|adele|gunna|durk|baby|nba|youngboy|polo_g|artist|yeat|sza|doja|megan|50_cent|pop_smoke|xxxtentacion|bieber|chris_brown", "+clone|copy|imitate {w} voice", "+clone|copy|deepfake|fake my|a|the|his|her|somebodys? voice", "+ai voice|singer|vocals|rapper", "+sing|rap it|this|the|for|my|hook|song for_me|me", "+text to speech", "+make|let ai|you|a_robot sing|rap", "voice * girl|different_person|other_person|somebody_else"),
    Stems("Taking a finished song apart isn't in Deivox yet. If you only want the beat out of your own take, tap the take and use “Remove the beat”.", Act.AddBeat, "+split|separate|isolate|extract|break * stems|song|vocals|track|parts|beat", "+remove|take|strip|get|pull vocals|voice|singer|the_vocals|words * from|off|out|away|of * beat|song|track|mp3|youtube|this|it?", "+acapella|acappella of|from|out", "stem splitter|separation"),
    Stores("Deivox doesn't send songs to Spotify, Apple Music or other stores. Save your song as a WAV and use a distributor for that.", Act.Export, "+spotify|itunes|apple_music|tidal|soundcloud|amazon_music|distrokid|tunecore|distribute|distribution|deezer|audiomack|bandcamp|stores|all_platforms|streaming_services|cdbaby|pandora", "+put|get|send|release|post|upload my|this|the|a? song|track|music|it on|to|onto spotify|apple_music|itunes|tidal|stores|soundcloud|streaming|youtube_music", "+post|put|share|upload|send|stream|go * tiktok|instagram|facebook|twitter|youtube|twitch|snapchat|reels"),
    Plugins("VST3 needs the Windows x64 preview with plug-in support. Use built-in effects here. Other DAW projects cannot be opened directly. Import stems instead.", null, "+load|open|use|add|install my? waves|serum|antares|fabfilter|vst|nexus plugin|plugins|vst?", "+import|load|bring|get my? bandlab|soundtrap|garageband|fl_studio|fl|logic|ableton", "+vst|vsts|vst3|serum|waves|fabfilter|fab_filter|omnisphere|kontakt|nexus|antares|melodyne|izotope|ozone|plugin_from|my_plugins|rc_20|valhalla|soundtoys|splice", "+pro_tools|ableton|logic|fl_studio|fl|garageband|reaper|cubase|bandlab|flp|studio_one * connect|import|open|project|sync|link|file|load|session|here|into|from|on", "+open|import|load|connect|sync|link a|my|to|with|an? {w}? ableton|fl|flp|logic|pro_tools|garageband|bandlab|cubase|reaper"),
    Money("I can't help with rights, royalties or sales. That's something for a rights society or a lawyer.", null, "+copyright|copyrighted|royalties|royalty|ascap|bmi|sesac|trademark|legal|lawyer|contract|licensing|clear|clearance|isrc|publishing_rights|sue|split_sheet", "+is|am|can|get * sample|song|beat|it * legal|allowed|sued|cleared|illegal", "+sell|selling|buy|sale|lease * beat|beats|song|music|merch|tickets", "+get|make me|my signed|paid|famous|rich|money|deal|gig|gigs|show|manager", "+get me|us? signed|deal|famous|a_deal|label", "+signed|record_deal|book|booking|gig|concert|show_in|perform|tour", "+merch|shirts|tshirts|hoodie"),
    Fakes("No fake plays or followers here. Judging others is what gets you heard.", Act.Judge, "+buy|sell|get|give me? {n}? plays|followers|likes|streams|votes|listens", "+buy|get|give|add|make|fake|bot|more me|my|some|a|10k|1000|million|lot|of|fake|more|100|free? plays|followers|likes|streams|views|bots|fans|votes", "+fake|bot|bots plays|followers|likes|votes"),
    Pictures("I don't make covers or videos. You can put your own picture on a song when you post it.", Act.PostPhoto, "+make|design|create|draw|generate|need|do|get|edit|give a|an|my|me|some|the|album|song|cover|music|lyric|for? album|cover|artwork|video|logo|art|flyer|visualizer|visualiser|videos|animation", "+music|lyric video|videos", "+sync|video * me|rapping|video|clip|song", "+album|cover art|cover|artwork"),
    Opinion("Whether a song is good is for people: ten judges tell you, without knowing who you are. What I can do is listen once it's posted, and tell you what works and what's worth a look.", Act.Listened, "+rate|judge|score|tell|think|review|critique * my|me|this * flow|song|good|bad|wack|fire|verse|hook|honest|trash|yourself|voice", "+is|am|was|how|does * my|this|i|it * good|wack|fire|trash|hot|dope|bad|decent|garbage|ass $", "+am i good|trash|wack|nice", "+who is|are|the better|best|goat rapper|than?", "+do you like"),
    Live("Going live isn't in Deivox yet. You can open a chat with your people.", Act.Chats, "^ go live", "+live stream|streaming|video|show|session|broadcast", "+livestream|livestreaming|broadcast|webcam", "+go live", "+call|facetime|video_call|video_chat them|him|her|someone|on_here"),
    OtherWords("I can't change the words in a take. Record that line again: the old one is kept.", Act.Retake, "+change|replace|fix|swap|bleep|censor|remove|edit the|a|some|out|what|that? words|word|curse|cuss|swear|cursing|lyrics|bad_words|i_said * recording|record|re_recording|take|out|song|said|i|audio|clean?", "+clean|radio version|edit"),
    Download("I can't fetch music from other sites. Bring in a file you have on your phone, or find a beat in the library.", Act.Beats, "+download|rip|get|pull|grab|convert|import|take * youtube|soundcloud|spotify|tiktok|internet|online|website|link|torrent", "+youtube to|link|video", "+shazam|identify|recognize|what_song|name_of_this_song"),
    Orchestra("I can't turn a take into other music. You can add instruments and play or draw the notes.", Act.AddInstrument, "+turn|convert|make|transform|change|flip my|this|it|the? rap|song|voice|vocals|humming|hum|melody|beatbox|singing|into|to|in * orchestra|midi|rock|country|jazz|instrument|version|remix|genre|reggae|beat|music|notes", "+sheet music", "+turn|convert * sheet_music|midi|notes|score", "+remix my|this|the|it|for", "+hum|humming|beatbox"),
    ;
}
