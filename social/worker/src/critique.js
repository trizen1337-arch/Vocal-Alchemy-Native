// What a judge's words are worth, by rules: do they name a part of the song,
// do they say what to change or keep, are they written for this song, and do
// they go with the marks given? Harsh is fine. Nothing here hides a comment or
// mutes anybody: it moves credits and rank, and people do the rest.

const any = (...w) => new RegExp(`\\b(?:${w.join('|')})\\b`, 'g');

// Parts of a song, by which of the three marks they belong to.
const PARTS = {
  bars: any('bars?(?! ?\\d)', 'lyrics?', 'lyrical(?:ly)?', 'lyricism', 'lines?', '(?:punch|one)[ -]?liners?', 'punch ?lines?', 'rhym(?:e|es|ing|in)', 'schemes?', 'word ?play', 'metaphors?', 'similes?', 'story(?:telling|line)?', '(?:the|your|ur|ya|great|crazy|serious|cold|good|nice|weak) pen(?: ?game)?', 'pen ?game', 'ideas?', '(?:your|ur|the|good|great|strong|lazy|serious|top) writing', 'writing (?:is|was|on|here)', 'content', 'subject matter', 'topics?', 'concept', 'multis', 'multi ?syllab\\w*', 'entendres?', 'quotables?', 'filler', 'cliches?', 'references?', 'imagery', 'vocab(?:ulary)?', 'words'),
  delivery: any('flows?', 'delivery', 'cadences?', 'voices?', 'vocals?', 'vox', 'tone', 'breath(?:s|e|ing)?(?: control)?', 'out of breath', 'pocket', 'timing', 'pronunciation', 'enunciat\\w*', 'annunciat\\w*', 'articulat\\w*', 'diction', 'ad ?libs?', 'harmon(?:y|ies|ize|izing)', 'singing', 'sing', 'sung', 'auto ?tune', 'tuning', 'pitch(?:y|ed|ing)?', 'projection', 'project', 'mumbl\\w*', 'rasp(?:y)?', 'doubles', 'falsetto', 'inflections?', 'the takes?', 'your takes?', 'energy', 'emotions?', 'off ?beat', 'on beat', 'off ?key', 'stack(?:s|ed)?', 's sounds', 'lead vocals?', 'your lead', 'the lead', 'chops', 'backgrounds?', 'back(?:ing|ups?)', 'accent', 'octaves?', 'impression', 'punch ?ins?', 'humou?r', '(?:a|half a) (?:beat|bar) (?:behind|ahead|late|early)', '(?:rapping|singing) like'),
  song: any('hooks?', 'chorus(?:es)?', 'refrain', 'verses?', 'vers', '(?:1st|2nd|3rd|first|second|third|last|both|opening|final) (?:verse|half|part|hook|part)', 'intros?', 'outros?', 'bridge', 'pre ?(?:hook|chorus)', 'post ?hook', '(?:the|this|that|ya|ur|your|crazy|hard|fire|nice|dope|cold|ugly|stupid|sick) beat', 'beats?(?= (?:loud|quiet|low|over|under|is|was|too|goes|go|hard|fire|switch|drop|drowns?|overpowers?|sounds?|needs?|kinda|dont|doesnt|on|selection|choice|and|but|got|has|just|slaps|knocks|cold|crazy))', 'instrumental', 'production', 'mix(?:ed|ing|down)?', 'master(?:ed|ing)?', '808s?', 'bass ?(?:line)?', 'sub', 'kicks?', 'snares?', 'claps?', '(?:hi ?)?hats?', 'hi hats?', 'drums?', 'percussion', 'samples?', 'melod(?:y|ies)', 'synths?', 'pianos?', 'guitars?', 'strings', 'horns', 'keys', 'low ?end', 'lows', 'highs', 'high ?end', 'mids', 'treble', 'reverb', 'delay', 'echo', 'compress(?:ion|or|ed)', 'eq(?:ing)?', 'volumes?', 'levels', 'gain', 'structure', 'arrangement', 'transitions?', 'the drop', 'beat ?(?:switch|drop)', 'switch ?up', 'ending', 'length', 'tempo', 'bpm', 'title', 'pan(?:ned|ning)', 'track(?= (?:is|was) (?:too|over|under))', 'mic(?= (?:sounds?|quality|is|was|noise|placement|clip))', 'recording', 'recorded (?:this |it |that )?(?:in|on|with)', '(?:to|from|off|near) the mic', '(?:your|ur|the) room', 'loops?', 'gun ?shots?', 'sound effects?', 'fx', '(?:it|song|track|this|that) (?:just )?(?:ends?|ended|ending|stops|stopped) (?:abrupt\\w*|sudden\\w*|out of|outta|too|like|way|early|so|with)', '(?:sound|audio|recording) quality', '(?:new|terrible|bad|good|better|cheap) mic', 'pauses?', 'background noise', 'room noise', 'hiss', 'layers?'),
};
const PART = [PARTS.bars, PARTS.delivery, PARTS.song];

// Where in the song.
const PLACE = /\b\d{1,2}:[0-5]\d\b|\b(?:at|around|by|after|past|til|till|until|like|about|the) (?:the )?(?:\d+|one|two|three|half) ?(?:s|sec|secs|seconds|min|mins|minutes?)(?: mark| in)?\b|\b(?:first|last|opening|final|next) (?:few |couple |\d+ |two |four |eight |sixteen )?(?:bars?|lines?|seconds|secs)\b|\b(?:first|last|next) (?:4|8|12|16|24|32|four|eight|twelve|sixteen)\b|\b(?:second|first|2nd|1st|3rd|third|last|final) (?:verse|half|hook|chorus|part|time)\b|\bverse (?:\d|one|two|three)\b|\b(?:right )?(?:before|after|into|out of|during|end of|start of|top of) (?:the |each |every |that |your )?(?:hook|chorus|verses?|bridge|drop|intro|outro|switch)\b|\bhalf ?way\b|\bthe (?:very )?(?:end|start|beginning|top)\b|\bbegg?inning\b/g;

// What can be done about it, or what is wrong in so many words.
const FIX = any(
  'too (?:\\w+ )?(?:loud|quiet|low|high|long|short|fast|slow|busy|dry|wet|much|many|early|late|soon|simple|safe|similar|bright|dark|thin|harsh|hard|heavy|soft|far|close|clean|empty|crowded|repetitive|basic|sharp|boomy|muddy|monotone?|big|wide|narrow|deep)',
  '(?:not|aint|isnt|wasnt|dont have|doesnt have|didnt have) enough', 'lacks?', 'lacking', 'missing', 'miss(?:es)? (?:the|a)', 'no (?:low ?end|bass|energy|emotion|dynamics?|hook|chorus|structure|space|punch|variation|clarity|breath control|presence|layers|adlibs|melody|pocket|concept|transition)',
  'drown(?:s|ed|ing)?', 'bur(?:y|ied|ying)', 'clip(?:s|ped|ping)?', 'distort(?:s|ed|ing|ion)', 'peak(?:s|ed|ing)?', 'mudd(?:y|ies|ied)', 'muffled', 'harsh', 'tinny', 'boomy', 'boxy', 'nasal', 'sibilan\\w*', 'hiss(?:es|ing|y)?', 'crackl\\w*', 'robotic', 'washed out',
  'off ?(?:beat|key|time|pitch|tempo|sync)', 'out of (?:pocket|key|breath|tune|sync|time)', 'pitchy', 'flat', 'rush(?:es|ed|ing|in)?', 'drag(?:s|ged|ging|gin)?', 'repetitive', 'repeat(?:s|ed|ing)? (?:itself|yourself|the same|too)', 'same (?:flow|cadence|rhyme|pattern|line|word|melody|tone|thing)', 'monotone?', 'predictable', 'generic', 'lazy', 'forced', 'awkward', 'choppy', 'sloppy', 'cluttered', 'overpower\\w*', 'overshadow\\w*', 'clash\\w*', 'fight(?:s|ing)?(?: with)?', 'step(?:s|ping|pin)? on', 'cover(?:s|ing|ed) (?:up )?(?:the|your|ur)', 'louder than', 'quieter than', 'competing',
  '(?:cant|couldnt|cannot|can not|barely|hard to|could not|can barely|could barely|cant even|couldnt even) (?:\\w+ )?(?:hear|understand|make out|tell|follow|catch)', 'lost me', 'lose(?:s)? (?:me|steam|energy|focus)', 'fell off', 'falls? (?:off|apart|flat)', 'dies? (?:out|down|off)', 'goes nowhere', 'went nowhere', 'kills? the (?:energy|vibe|momentum)', 'never (?:switch|chang|land|drop|build|pay)\\w*', 'cut(?:s)? off', 'stops? (?:out of|outta|too)', 'drop(?:s|ped) off', 'coast(?:ed|ing|s)', 'sounds? (?:like (?:it was |its |you |u |youre |ur )?(?:recorded|reading|read|bored|tired|asleep|sleepy|sleep|half asleep|in a (?:can|bathroom|closet|tunnel)|a phone|whispering|mumbling|running|run out)|bored|tired|sleepy|asleep|unsure|thin|empty|hollow|unfinished|rushed|forced|far away)', 'filler', 'cliches?', 'bite off', 'biting', 'compet(?:e|es|ing) with', 'eat(?:s|ing) (?:up )?(?:the|your|everything|all|into)', 'mush(?:y)?', 'abrupt(?:ly)?', 'suddenly', 'distracting', 'sleepy', 'downhill', '(?:feels?|felt|sounds?) (?:\\w+ )?(?:small|empty|long|short|thin|rushed|slow|fast|off|forced|unfinished|flat|tight|cramped|cheap|stiff|stuck|lost|random|out of place)', '(?:super|way|so|really|mad|hella) (?:loud|quiet|low|long|short|sharp|busy|dry|wet|high)', 'at the same time', '(?:dont|doesnt|didnt|not) (?:really )?(?:say|mean|saying|go|goes|connect|match|blend|gel|add)(?: \\w+)?', 'all over the place', 'reading (?:it )?off', 'only (?:one|1|two|2)', 'over and over', 'on (?:both|every) (?:verse|bar|line|side)\\w*', 'crack(?:s|ed)?', 'pulls? (?:me|you) out', 'takes? (?:me|you) out', 'hiding', 'mumbl\\w*', '(?:aint|isnt|not) (?:\\w+ing)',
);
const DO = any(
  '(?:turn|bring|push|pull|crank|dial|boost|raise|lower|move|take|put|back|tone|bump|mix) (?:\\w+ ){0,4}(?:up|down|back|forward|in|out|off|closer|earlier|sooner|later|lower|higher)', 'raise', 'lower', 'boost', 'cut (?!off)', 'trim', 'shorten', 'extend', 'stretch', 'slow (?:\\w+ )?down', 'speed (?:\\w+ )?up', 'tighten', 'loosen',
  'get (?:\\w+ ){1,3}(?:out|closer|louder|tighter|right|to)', 'get closer', 'edit', 'spread', 'memorize', 'wake up', 'hang (?:some|a|up)', 'write (?:it|that|the|to|a|an|about|more|another)', 'hum ', 'swell', 'automate', 'compression', 'would (?:\\w+ )?(?:fix|help|set|sound|hit|make|work|go|give|cut|be|love|like|have)', 'it(?:d| would|ll) (?:\\w+ )?(?:\\w+)', 'maybe', 'wish', 'more \\w+ like (?:that|this)', 'needs? (?:something|another|more|less)', 'consider', 'imagine', 'what if', 'how about', 'why not', 'bigger',
  'add(?: |ing)', 'remove', 'take (?:\\w+ ){0,3}(?:out|away|off)', 'get rid of', 'lose the', 'drop the', 'ditch', 'swap', 'replace', 'switch(?:ing)? (?:\\w+ ){0,3}(?:up|to|flows?|it)', 'change (?:the|your|ur|up|that|it)', 'vary', 're ?record', 're ?do', 'redo', 're ?sing', 're ?track', 're ?write', 'rewrite', 'punch (?:\\w+ )?in', 'punch (?:it|that)', 'layer', 'double (?:the|your|up|that|it)', 'stack', 'pan ', 'leave (?:\\w+ ){0,2}(?:space|room|gaps?)', 'let (?:it|the \\w+|that \\w+|them|ur \\w+|your \\w+) (?:breathe|ride|play|hit|sit|ring|go)', 'breathe', 'pause', 'enunciate', 'project', 'use (?:a|an|more|less|some)', 'eq', 'compress', 'de ?ess', 'gate', 'side ?chain', 'fade', 'start (?:with|on|it|off|the)', 'end (?:with|on|it)', 'build (?:\\w+ ){0,4}(?:around|on|up|to|from|more)', 'lean into', 'stop (?:\\w+ing|\\w+in)', 'quit (?:\\w+ing|\\w+in|the)', 'sing (?:it|that|the|more)', 'open with', 'come in', 'comes? in (?:earlier|sooner|quicker|faster|harder)', 'hit (?:sooner|earlier|harder)', 'more (?:of|space|room|energy|emotion|bass|low ?end|volume|variation|dynamics?|reverb|delay|adlibs|ad libs|layers|punch|presence|clarity|air|breath|control|confidence|melody|story|detail|bars|punchlines|feeling|aggression|bounce|contrast|different)', 'less (?:of|reverb|delay|autotune|bass|treble|echo|words|filler|adlibs|ad libs|effects|compression|is more|busy)', '(?:needs?|could use|want(?:ed)?|would like|wouldve liked|needed|give it|give the \\w+) (?:a |an |some |more |another |to (?!work|improve|be better|get better))', 'try ', 'instead', 'louder', 'quieter', 'longer', 'shorter', 'softer', 'wider', 'earlier', 'sooner', 'simplif\\w*', 'separate', 'practice (?:\\w+ ){0,3}(?:breath|with|to|on)', 'should(?:ve)? (?:be|have|start|end|come|hit|go|stay|come)', '(?:id|i would|i d) (?:\\w+ )?(?:\\w+)',
);
// Vague advice: true of any song.
const VAGUE = any('needs? (?:some |a lot of |more |alot of )?(?:work|improvement|improving|help)', '(?:do|be|get|could be|can be|gotta be|should be|shouldve been) better', 'improve', 'work on (?:it|your|ur|the|that|this)', 'step (?:it|ya|your|ur) (?:\\w+ )?up', 'keep (?:it up|going|grinding|working|pushing|at it|doing (?:your|ya|ur|you) thing)', 'practice(?: more)?', 'try (?:again|harder)', 'better luck');
const KEEP = any('keep (?!it up|going|grinding|working|pushing|at it|doing (?:your|ya|ur) thing)', '(?:dont|do not|never) (?:change|touch|lose|cut|drop)(?! a thing| anything| nothing)', 'more of (?:that|this|those)', 'stuck in my head', 'stays? with (?:me|you)', 'caught (?:me|my)', 'got me', 'gave me (?:chills|goosebumps)', 'goosebumps', 'chills', 'best (?:part|line|bar|verse|thing|moment)', 'fav(?:e|orite|ourite)?', 'stood out', 'stands out', 'highlight', 'standout', 'strongest', 'stronger than', 'better than the', 'rewound', 'ran (?:it|that) back', 'run (?:it|that) back', 'pulls? (?:me|you) in', 'made (?:it|me|that|the \\w+) \\w+', 'makes (?:it|me|the|that|you) \\w+', 'really works', 'works? (?:well|perfect|great|so well|because|cause|cuz)', 'fits?', 'lands?', 'landed', 'sits? (?:right|perfect|nice|well|so)', 'in the pocket', 'love (?:how|when|the way|that you|where)', 'like (?:how|when|the way|that you|where)', 'loved (?:how|when|the way|that you|where)', 'liked (?:how|when|the way|that you|where)', 'the way (?:you|the|it|he|she|u|that)', 'glues?', 'carr(?:y|ies|ied)', 'saved', 'rare');
const WHY = any('because', 'cause', 'cuz', 'coz', 'bc', 'since', 'so (?:it|that|they|the|you|your|we|u)', 'reminds? (?:me )?of', 'makes?', 'made', 'which', 'where', 'when');

const GOOD = any('fire', 'fye', 'heat', 'heater', 'dope', 'cold', 'coldest', 'hard', 'harder', 'hardest', 'crazy', 'insane', 'nuts', 'sick', 'nasty', 'filthy', 'disgusting', 'stupid', 'dumb (?:hard|good|fire|cold)', 'tough', 'clean', 'crisp', 'smooth', 'catchy', 'great', 'good', 'nice', 'amazing', 'awesome', 'beautiful', 'perfect', 'solid', 'strong', 'stronger', 'excellent', 'incredible', 'deep', 'clever', 'creative', 'unique', 'original', 'love', 'loved', 'enjoy(?:ed)?', 'like(?:d)? (?:the|your|this|it|that|how|ur)', 'slaps?', 'slapped', 'bangs?', 'banger', 'bangin', 'knocks?', 'knockin', 'bumps', 'goated', 'goat', 'elite', 'legendary', 'classic', 'fresh', 'vibes?', 'vibey', 'wavy', 'smacks', 'hits', 'ate', 'bodied', 'murdered', 'killed (?:it|this|that)', 'killin', 'killing (?:it|this)', 'snapped', 'went (?:in|off|crazy|hard|stupid)', 'goin(?:g)? (?:in|off|crazy|hard|stupid)', 'goes (?:hard|crazy|stupid|dumb|off)', 'go (?:hard|crazy|stupid|dumb|off)', 'beast', 'monster', 'menace', 'animal', 'gas', 'bussin', 'valid', 'on point', 'top tier', 'impressive', 'talented', 'gem', 'masterpiece', 'w', 'praisepic', 'ugly in the best', 'pull(?:s|ed) (?:me|you) in', 'works', 'tight', 'polished', 'pro(?:fessional)?', 'there');
const BAD = any('trash', 'garbage', 'rubbish', 'wack', 'whack', 'weak', 'weaker', 'weakest', 'bad', 'worse', 'worst', 'terrible', 'horrible', 'awful', 'ass', 'buns', 'cheeks', 'doo ?doo', 'dog ?(?:shit|water)', 'sucks?', 'sucked', 'mid', 'meh', 'boring', 'bored', 'corny', 'cringe', 'lame', 'poor', 'poorly', 'annoying', 'amateur', 'basic', 'bland', 'dull', 'empty', 'messy', 'mess', 'rough', 'painful', 'unlistenable', 'a joke', 'hated?', 'dislike', 'didnt like', 'dont like', 'not (?:good|great|it|hitting|there|feeling)', 'aint (?:it|good|hitting)', 'wasnt (?:good|it|feeling|hitting)', 'dont (?:work|fit|land|hit|make sense)', 'doesnt (?:work|fit|land|hit|make sense|sit)', 'didnt (?:work|fit|land|hit|do it|make sense|sit)', 'l', 'booty', 'badpic', 'overrated', 'nah', 'unfinished', 'half baked');
// Words that put a whole song down and say nothing about it.
const DISMISS = any('trash', 'garbage', 'rubbish', 'wack', 'whack', 'worst', 'terrible', 'horrible', 'awful', 'ass', 'buns', 'cheeks', 'doo ?doo', 'dog ?(?:shit|water)', 'sucks?', 'sucked', 'unlistenable', 'a joke', 'badpic', 'l (?:song|artist|track|rapper)', 'cringe', 'pathetic', 'embarrassing', 'delete', '(?<!\\w )skip(?:ped)?(?! \\w)', 'horrendous', 'atrocious', 'disgrace', 'bo+', 'trash can');
// Said to the person, not about the song.
const PERSON = any('talentless', 'no talent', 'zero talent', 'clown', 'loser', 'idiot', 'moron', 'bum', 'goofy', 'dummy', '(?:you|u|ur|youre|your|bro|he|she) (?:\\w+ ){0,2}(?:suck|trash|garbage|ass|wack|weak|lame|corny|dumb|stupid|ugly|broke|pathetic|a joke|embarrassing|washed)(?! (?:hard|good|fire|cold|crazy|nice|nasty))', '(?:quit|stop) (?:rap|mak|record|sing|post|upload|try|embarrass)\\w*', 'give (?:it )?up', 'hang it up', 'delete (?:this|it|ur|your|that)', 'uninstall', '(?:get|find) (?:a|another|u a|you a) (?:real |new |different )?(?:job|hobby)', 'day job', 'never (?:rap|sing|record|post|make)\\w*(?: \\w+){0,2} again', 'dont (?:rap|sing|record|post|quit your)', '(?:cant|cannot) (?:rap|sing)', 'lied to you', 'nobody (?:\\w+ )?(?:want|ask|care|like|listen|takes)\\w*', 'no ?one (?:\\w+ )?(?:want|ask|care|like|listen)\\w*', 'waste(?:d)? (?:of )?(?:my )?time', 'ears (?:are |r )?(?:bleed|hurt)\\w*', 'bleed(?:ing)? ears', 'embarrass(?:ing)? yourself', 'go back to', '(?<!man |bro |oh |omg |nah )shut up(?! (?:this|that|its|man))', 'stfu', 'embarrassed', 'mcdonalds', '(?:toddler|dog|cat|grandma|granny|baby|kid|sister|mom|mama) (?:could|can|raps?|sings?|writes?)', 'uninstalling', 'fans', 'girl left', 'unhear', 'hope (?:your|ur|you) (?:\\w+ )?(?:breaks?|stops?|quits?|fails?|lose)', 'who told you', 'whoever told you', '(?:your|ur|yo|ya) (?:mom|mama|moms|momma) (?:so|is|raps?|sings?|better|could|can)', '(?:throw|threw|throwing) up', 'vomit', 'puke', 'not for you', 'go home', 'you will never', 'never make it', 'fries in the bag', 'strangled', 'dying', 'chalkboard', 'hurts? to (?:listen|hear)', '(?:for the love of|oh my) god stop', 'get off (?:the|my) (?:mic|phone|stage)', 'delete (?:\\w+ )?(?:account|page|channel)', 'dumb (?:song|person|ass)', 'let (?:bro|him|her|you) cook', 'rock bottom', 'wannabe', 'poser', 'corn ?ball', '(?:this|some|total|straight) (?:bs|bullshit)', 'fart(?:s|ed|ing)?', 'to save (?:ur|your) life', 'better than (?:you|u)', 'take (?:his|her|your|ur|the|this|that) mic', 'never (?:ever )?(?:do|make|post|record|play) (?:this|that|it)', '(?:trash|garbage|ass|wack|weak|dumb|booty) (?:artist|rapper|singer|person)', '(?:please|just) stop', '(?:my|those) (?:\\w+ )?(?:minutes?|mins?|seconds|time) back', '(?:bro|he|she|you|u|dude|buddy) (?:really )?thinks? (?:hes|shes|he|she|you|u|youre|they)', 'get (?:this|that|it) (?:off|away)', '(?:a|you|u|youre|ur|you are) nobody', 'bitch', 'pussy', 'hoe');
// Never paid, whatever else is said.
const HATE = any('kys', 'kill (?:yourself|urself|yaself|ur self|your self)', 'go die', 'hope you die', 'neck yourself', 'end yourself', 'f+a+g+(?:g?ots?|s)?', 'n+i+g+e+r+s?', 'retard(?:s|ed)?', 'tranny', 'spics?', 'chinks?', 'kikes?', 'ill (?:kill|shoot|find|beat) (?:you|u)', 'gonna (?:kill|shoot|beat) (?:you|u)');
const PROMO = any('(?:the|my|some|get|need|want|for) (?:\\w+ )?credits?', 'i judge yours', 'rate mine', 'follow (?:me|back)', 'follow for', 'f4f', 'check (?:out )?(?:my|me)', 'my (?:page|channel|profile|new song|new track|latest|mixtape|soundcloud|spotify|youtube)', 'hit my (?:line|dm|dms)', 'dm me', 'i (?:sell|make) beats', 'i (?:do|offer) (?:mixing|mixes|features)', 'link in', 'like (?:mine|my)', 'listen to (?:my|mine)', 'https?', 'www', 'sub to');

// Praise that sounds like an insult, and the filler "ass" in "hard ass beat".
const TWISTS = [
  [/\b(hard|cold|crazy|nice|good|raw|clean|smooth|tough|dope|fire|big|long|bad|wild|deep|catchy|nasty|fat|sad|lazy|weak|boring|corny|loud) ass(?= \w)/g, '$1'],
  [/\bbad ?ass\b/g, 'great'], [/\btrash (?:talk\w*|bag)\b/g, 'talk'], [/\b(?:kick(?:s|ed|ing)?|beat|whoop\w*|work(?:ed)?|bust\w*) (?:\w+ )?ass\b/g, 'great'],
  [/\b(?:the |this |that )?shit (?=(?:is |was |go |goes |hit |hits |slap|bang|knock)?(?:hard|crazy|fire|cold|dope|stupid|different|slaps?|bangs?|knocks?|tough|go|goes|hits?)\b)/g, 'it '], [/\bthe shit\b/g, 'great'],
  [/\b(?:not|aint|isnt|wasnt|never|far from|no) (?:\w+ )?(?:bad|trash|garbage|wack|weak|mid|boring|terrible|corny)\b/g, 'good'],
  [/\b(?:stupid|dumb|ridiculous|nasty|ugly|sick|disgusting|filthy|criminal) (hard|good|fire|cold|crazy|dope|nice|flow|flows|work|beat|bars|with it)\b/g, 'crazy $1'], [/\bugly\b(?= (?:beat|flow|bass|808))/g, 'crazy'],
  [/\b(?:cant|couldnt|cannot|couldnt even|cant even) (?:stop|get enough|hate|complain|front|lie|skip)\b/g, 'great'], [/\b(?:nothing|not much|not a thing|wouldnt|would not|dont|do not|no need to|no reason to) (?:to |id |i would |i d |really )?(?:change|fix|add|touch)(?: a thing| anything| nothing| much| here| it)?(?! \w)/g, 'perfect'], [/\bno (?:notes|complaints|skips|misses)\b/g, 'perfect'],
  [/\b(?:nothing|not a thing) (?:to change|to fix|to add|id change|i would change|i d change)\b/g, 'perfect'], [/\b(?:wouldnt|would not|dont) change (?:a thing|anything|nothing)\b/g, 'perfect'],
  [/\b(?:dont|do not|never|no need to) (?:stop|quit|give up)(?: (?:rapping|making|music|doing|recording|posting|it))*\b/g, 'great'], [/\bnobody (?:is |else |can |could |thats )?(?:doing|touching|touch|see|seeing|fucking with|fuckin with|sound|sounds|flows?|do it)\b/g, 'great'], [/\bnot too (\w+)\b/g, 'good'], [/\bworst (?:enemy|nightmare)\b/g, 'enemy'],
];
const PICTURES = [[/[🔥💯🐐👑💎🙌👏❤️😍🤩🚀⚡🏆🥇]/gu, ' praisepic '], [/[🗑🚮💩🤮🤢👎]/gu, ' badpic '], [/[😴🥱]/gu, ' boring ']];

const ENDS_IN = new Set('again begin within main plain pain train brain cabin latin villain margin origin bargain certain captain mountain remain contain explain obtain violin spin thin skin twin chain stain grain drain strain cousin ruin join coin complain captain entertain maintain curtain fountain refrain sustain terrain terrain login plugin dolphin satin admin muffin coffin penguin vain gain rain robin raisin protein'.split(' '));

/** One way to write everything: "Can't", "cant" and "can’t", "fiiiire" and "fire", "a$$" and "ass". */
export function plain(text) {
  let s = String(text).normalize('NFKC').toLowerCase();
  for (const [re, w] of PICTURES) s = s.replace(re, w);
  s = s.replace(/[’‘`´]/g, "'").replace(/(\w)'(\w)/g, '$1$2').replace(/n't\b/g, 'nt');
  s = s.replace(/\ba\$\$/g, 'ass').replace(/\btr@sh\b/g, 'trash').replace(/\bsh[*!i1@]t/g, 'shit').replace(/\bf[*#@]+c?k/g, 'fuck').replace(/\bb[*!1]tch/g, 'bitch');
  s = s.replace(/([a-z])\1{2,}/g, '$1').replace(/\b(\w+?)in'(?=\s|$)/g, '$1ing');
  s = s.replace(/\b([a-z]{3,})in\b/g, (w, a) => (ENDS_IN.has(w) ? w : `${a}ing`)).replace(/\bnothing\b(?= (?:off|on) (?:my|your) )/g, 'nothing');
  s = s.replace(/\bw\/o\b/g, 'without').replace(/\bw\/\b/g, 'with').replace(/ad-?libs?/g, 'adlibs').replace(/hi-?hats?/g, 'hihats').replace(/(\w)-(\w)/g, '$1 $2');
  return s.replace(/[^\p{L}\p{N}:.,;!?\n%+ ]+/gu, ' ').replace(/[ \t]+/g, ' ').trim();
}

const hits = (re, s) => { re.lastIndex = 0; return [...s.matchAll(re)].map((m) => m[0].trim()); };
const has = (re, s) => { re.lastIndex = 0; return re.test(s); };

/** Whether a short text has something in it that is never all right. */
export const hateful = (text) => has(HATE, plain(text));
/** Which of the three marks these parts of a song belong to: bars, delivery, the song as a whole. */
export const belongs = (parts) => PART.map((re) => parts.some((p) => has(re, p)));

/** Words that carry a comment, for telling whether two of them are the same one. */
export const wordsOf = (text) => (plain(text).match(/[\p{L}\p{N}]+/gu) ?? []);

/** How alike two comments are, 0 to 1, by their runs of three words. */
export function alike(a, b) {
  const runs = (w) => { const s = new Set(); for (let i = 0; i + 3 <= w.length; i++) s.add(w.slice(i, i + 3).join(' ')); return s; };
  const x = wordsOf(a), y = wordsOf(b);
  if (x.length < 6 || y.length < 6) return x.join(' ') === y.join(' ') && x.length >= 4 ? 1 : 0;
  const p = runs(x), q = runs(y); let same = 0;
  for (const r of p) if (q.has(r)) same++;
  return same / Math.min(p.size, q.size);
}

/**
 * Reads one comment. [marks] are what the judge gave, [before] what the same
 * judge wrote on other songs, [lyrics] the words of this one.
 *
 * kind: useful (pays), thin (about this song, but not what to do), generic,
 * insult, hate, pasted, off (doesn't go with the marks), unread (not in a
 * language the rules know), none.
 */
export function readCritique(text, { marks = null, before = [], lyrics = '' } = {}) {
  let s = plain(text);
  const none = { kind: 'none', points: 0, parts: [], fixes: [], keeps: [], places: [] };
  if (!s || !wordsOf(text).length) return none;
  if (has(HATE, s)) return { ...none, kind: 'hate', points: -1 };
  for (const [re, w] of TWISTS) s = s.replace(re, w);

  const words = s.match(/[\p{L}\p{N}]+/gu) ?? [];
  const parts = new Set(), fixes = new Set(), keeps = new Set();
  const places = new Set(hits(PLACE, s));
  const says = [0, 0, 0], all = { good: 0, bad: 0 }; // what is said of bars, delivery and the song as a whole
  const quote = [...String(text).matchAll(/["“”]([^"“”]{6,120})["“”]/g)].map((m) => plain(m[1]));
  let about = null, why = 0, more = new Set();
  for (const c of s.split(/[.,;!?\n]+| but | though | however | although | tho | yet /).map((x) => x.trim()).filter(Boolean)) {
    const here = PART.map((re) => hits(re, c)), named = here.flat();
    named.forEach((p) => parts.add(p));
    if (named.length) about = here;
    const on = named.length ? here : about, there = hits(PLACE, c).length > 0 || quote.length > 0;
    if (on || there) {
      hits(VAGUE, c).length || [...hits(FIX, c), ...hits(DO, c)].forEach((f) => fixes.add(f));
      hits(KEEP, c).forEach((k) => keeps.add(k));
      if (has(WHY, c)) why++;
      for (const w of c.replace(GOOD, ' ').replace(BAD, ' ').match(/[\p{L}]{3,}/gu) ?? []) if (!EMPTY.has(w)) more.add(w);
    }
    const good = hits(GOOD, c).length + hits(KEEP, c).length, bad = hits(BAD, c).length + hits(FIX, c).length, way = Math.sign(good - bad);
    if (way > 0) all.good++; else if (way < 0) all.bad++;
    if (way && named.length) here.forEach((h, i) => { if (h.length) says[i] += way; });
  }
  for (const p of parts) for (const w of p.split(' ')) more.delete(w);
  // Empty praise is a small vocabulary, what can be said about a song is not. So where a part is named and enough
  // is left once the empty words are gone, something was said, even in words no list has.
  const told = more.size >= 2;
  // The words of the lists strung together, without a sentence around them.
  const strung = words.length >= 7 && (words.filter((w) => GLUE.has(w)).length / words.length < 0.1 || new Set(words).size / words.length < 0.6);
  // A line of the song that is quoted is a place in it.
  const sung = plain(lyrics);
  for (const q of quote) if (sung.includes(q) || q.split(' ').length >= 4) places.add(q);

  const specific = Math.min(2, (parts.size ? 1 : 0) + (parts.size > 2 ? 0.5 : 0) + (places.size ? 1 : 0));
  const useful = Math.min(2, (fixes.size ? 1 + Math.min(0.5, (fixes.size - 1) * 0.25) : 0) + (keeps.size ? 1 : 0) + (why && (fixes.size || keeps.size) ? 0.5 : 0) + (told && !fixes.size && !keeps.size ? 1 : 0));
  if (!parts.size && !known(words)) return { parts: [...parts], fixes: [...fixes], keeps: [...keeps], places: [...places], kind: 'unread', points: 0 };
  if (strung) return { parts: [...parts], fixes: [...fixes], keeps: [...keeps], places: [...places], kind: 'generic', points: 0 };
  const found = { parts: [...parts], fixes: [...fixes], keeps: [...keeps], places: [...places] };
  const joking = has(/\b(?:jk|j k|just kidding|jus playing|just playing|im playing|kidding)\b/g, s);
  const insult = !joking && (has(PERSON, s) || (has(DISMISS, s) && all.good === 0));

  // With nothing to go on but an insult or an advert, what is left over isn't advice.
  const plainly = !fixes.size && (insult || has(PROMO, s));
  if (specific >= 1 && useful >= 1 && !plainly) {
    if (before.some((b) => alike(text, b) >= 0.6)) return { ...found, kind: 'pasted', points: -0.5 };
    if (against(marks, says, all)) return { ...found, kind: 'off', points: 0 };
    return { ...found, kind: 'useful', points: Math.min(1, 0.4 + (specific + useful - 2) * 0.3) };
  }
  if (insult && (!parts.size || has(PERSON, s))) return { ...found, kind: 'insult', points: -1 };
  if (words.length >= 6 && before.some((b) => alike(text, b) >= 0.8)) return { ...found, kind: 'pasted', points: -0.5 };
  if (has(PROMO, s)) return { ...found, kind: 'generic', points: 0 };
  if (parts.size || places.size) return { ...found, kind: 'thin', points: 0.1 };
  return { ...found, kind: 'generic', points: 0 };
}

/** Whether the words say the opposite of the marks. Only where it is plain: all praise with a 3, all complaint with a 9. */
function against(marks, says, all) {
  if (!marks) return false;
  const m = [marks.bars, marks.delivery, marks.impression];
  if (m.some((x) => x === null || x === undefined)) return false;
  const score = (m[0] + m[1] + m[2]) / 3;
  if (all.good && !all.bad && score <= 3.5) return true;
  if (all.bad > 1 && !all.good && score >= 8.7) return true;
  return [0, 1].some((i) => (says[i] > 0 && m[i] <= 2) || (says[i] < 0 && m[i] >= 10));
}

/** Words that stand in any comment and tell nothing by themselves. */
const EMPTY = new Set('the and for you your ure youre yours that this these those with was were are but not out all just like really very much more most some any one two gonna going get got gets getting give gives given bro bruh fam man dude homie dawg dog king queen twin brother sis gang song songs track tracks tracks music rap rapper rapping raps artist listen listening listened hear heard hearing love loved loving like liked good great nice best better keep kept make makes made making maker think thought know knew say says said saying tell told feel feels feeling felt want wants wanted need needs time times day today week year years ever never always still thing things something anything everything nothing way ways lot lots kind kinda sort sorta part parts what when where who why how have has had having did does doing done dont doesnt didnt isnt aint wasnt cant couldnt wont wouldnt will would could should can may might also too even then than there here them they their his her him she its it im ive ill ur yall we our us out off over under from into about after before because cause cuz since while real really deadass honestly ngl lowkey highkey literally actually definitely totally absolutely fr big huge whole every each other others another again overall super hella mad sound sounds sounding sounded beat beats hook hooks verse verses bars bar flow flows mix lyrics vocals voice delivery energy vibe vibes wow yeah yes yep nah lol lmao lmfao haha omg damn shit fuck fucking hell bless blessed god proud respect props salute shout shoutout page follow followed subscribe playlist repeat blow famous star radio career dream dreams hustle grind grinding work working worked hope soon next last first new old stay stays goes went gone come comes coming came look looks looking see seen sees show shows go let lets put puts take takes took people person everybody everyone somebody someone nobody world life heart soul style type taste type praisepic badpic singer sings friend vocal lyric rhymes rhyme delivery talent talented work works bless wish luck haters'.split(' '));
const GLUE = new Set('the a an is it its this that these those you your u ur i im my to of and in on for so too with was are be but like as at not dont if when where what how they them he she his her we our or n w ya yo more then than because cuz cause thats theres youre has have had get got do did can could would should will up out all no from by about into only some'.split(' '));
const COMMON = new Set('the a an is it its this that you your u ur i im me my to of and in on for so too very really just not no yes with was are be but like get got go more less at all what how if song track music bro man yo good bad nice great fire dope hard lol love best worst keep up out one two heard sound sounds praisepic badpic boring'.split(' '));
/** Whether these are words the rules can read at all. */
const known = (words) => words.length < 4 || words.filter((w) => COMMON.has(w) || GLUE.has(w) || EMPTY.has(w)).length / words.length >= 0.2;
