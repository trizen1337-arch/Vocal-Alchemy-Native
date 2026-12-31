// The words Deivox has for music (DMTC, docs/listener-radio/ARCHITECTURE.md).
// One list for everything that asks what a song is: the tags people pick,
// Barvis, Radio, what goes with what, the beat library.
//
// A line is one word for one thing. What is further in belongs to what it stands
// under. After it, in any order:
//   = other ways to say it       + a second thing it belongs to       ~ a neighbour: not the same, but whoever likes one may like the other
// A word stays forever once songs have it. New ones are added, old ones become
// another way to say something.
//
// Nothing here was counted from songs. The tree and the neighbours are written
// by hand, the way listeners group music, and they only ever decide what is
// brought up next to what. Nobody is told that their song is wrong.

import { styleKey } from '../listener/style.js';

/** Goes up when words or neighbours change, so that profiles made with an older one are made again. */
export const TAXONOMY = 1;

const SOUND = `
hip hop = rap, hiphop, hip-hop, rap music ~ r&b, funk, soul
  boom bap = boombap, boom-bap, golden era, 90s hip hop ~ jazz rap, lo-fi
  trap = trap music, atl trap ~ drill, southern
    dark trap = evil trap ~ memphis rap, drill
    melodic trap = sing rap, singing trap + melodic ~ trap soul
    latin trap = trap latino + latin ~ reggaeton
    hard trap ~ rage
    plugg = pluggnb, plug, plug music ~ cloud rap, r&b
  drill = drill rap ~ trap, grime
    uk drill = london drill ~ grime
    ny drill = new york drill, brooklyn drill, bronx drill ~ jersey club
    chicago drill = chiraq drill
    sample drill ~ boom bap
  melodic = melodic rap, melodic hip hop ~ melodic trap, r&b, pop
  lo-fi = lofi, lo fi, lofi hip hop, chillhop ~ boom bap, jazz rap, ambient
  underground = underground rap, underground hip hop ~ boom bap, abstract hip hop
  west coast = west coast rap, westcoast, cali rap ~ g-funk, southern
    g-funk = g funk, gfunk + funk
    hyphy = bay area, bay area rap ~ crunk, club
  southern = southern rap, dirty south, down south ~ west coast, crunk, trap
    memphis rap = memphis ~ phonk, crunk, dark trap
    chopped and screwed = screwed, chopped & screwed, slowed ~ cloud rap
    crunk ~ hyphy, club
    bounce = new orleans bounce ~ club, jersey club
    country rap = hick hop + country ~ trap
  east coast = east coast rap, new york rap ~ boom bap, ny drill
  detroit rap = detroit, detroit type ~ flint rap, west coast
    flint rap = flint, scam rap
  phonk ~ memphis rap, house
    drift phonk = brazilian phonk ~ baile funk, techno
  rage = rage rap, rage beat ~ hard trap, hyperpop, punk rap
  cloud rap = cloudrap ~ ambient, plugg, lo-fi
  emo rap = sad rap + emo ~ melodic, pop punk
  jazz rap = jazz hop, jazzy hip hop + jazz ~ boom bap, neo soul
  conscious hip hop = conscious rap ~ boom bap, jazz rap
  abstract hip hop = abstract rap, experimental hip hop, alternative hip hop ~ underground, art pop
  hardcore hip hop = hardcore rap ~ boom bap, horrorcore, rap metal
  horrorcore = horror rap ~ dark trap, memphis rap
  punk rap = trap metal, screamo rap + punk ~ rage, rap metal
  chopper = fast rap, speed rap ~ hardcore hip hop, chipmunk soul
  chipmunk soul = soul sample, soulful hip hop + soul ~ boom bap
  christian hip hop = christian rap, chh, gospel rap + gospel ~ trap, melodic
  pop rap = commercial rap + pop ~ melodic, club
  grime + electronic ~ uk drill, uk garage, drum and bass
  french rap = rap francais, rap français ~ drill, boom bap
  desi hip hop = indian hip hop ~ punjabi, trap
club = club rap, club music ~ jersey club, house, hyphy, dance pop
  jersey club = jersey, jersey drill ~ ny drill, house
  philly club ~ jersey club
  baltimore club = bmore club ~ jersey club, house
r&b = rnb, rhythm and blues, r and b ~ soul, hip hop, pop
  contemporary r&b = modern r&b ~ pop, trap soul
  alternative r&b = alt r&b, pbr&b, indie r&b ~ neo soul, ambient, trap soul
  trap soul = trapsoul + trap ~ alternative r&b, melodic trap
  90s r&b = new jack swing, old school r&b ~ hip hop, soul
  slow jam = slow jams, quiet storm ~ soul
soul = soul music ~ r&b, gospel, funk, blues
  neo soul = neo-soul, neosoul ~ jazz, alternative r&b, jazz rap
  southern soul ~ blues, gospel
  northern soul = motown ~ pop, funk
  blue-eyed soul ~ pop, soft rock
funk = funk music ~ soul, disco, hip hop
  disco = nu disco, nu-disco ~ house, dance pop
  boogie = electro funk, electro-funk ~ g-funk, disco
  jazz funk + jazz ~ jazz fusion
gospel = gospel music, praise, church music ~ soul, blues, choral
  contemporary gospel = urban gospel ~ r&b, christian hip hop
  traditional gospel = black gospel, choir gospel ~ soul, choral
  worship = praise and worship, ccm, contemporary christian ~ soft rock, folk
  southern gospel ~ country, bluegrass
blues = blues music ~ soul, rock, jazz, country
  delta blues = country blues, acoustic blues ~ folk
  chicago blues = electric blues ~ blues rock
jazz = jazz music ~ soul, blues, funk, classical
  bebop = hard bop, bop ~ cool jazz
  cool jazz = modal jazz ~ lo-fi, bossa nova
  smooth jazz ~ slow jam, funk
  jazz fusion = fusion + rock ~ jazz funk, progressive rock
  swing = big band ~ rockabilly
  manouche = gypsy jazz ~ swing, folk
  vocal jazz ~ soul, vocal pop
  latin jazz + latin ~ bossa nova, salsa
  free jazz = avant-garde jazz ~ noise, abstract hip hop
pop = pop music ~ dance pop, r&b, rock
  dance pop = dance-pop, dancepop ~ house, disco, club
  synth pop = synthpop, synth-pop + electronic ~ new wave, indie pop
  indie pop = bedroom pop, bedroom-pop + indie ~ dream pop, lo-fi
  dream pop = dreampop ~ shoegaze, ambient
  art pop = experimental pop, avant pop ~ alternative, abstract hip hop
  hyperpop = hyper pop, glitchcore, digicore + electronic ~ rage, emo rap
  electropop = electro pop + electronic ~ synth pop, dance pop
  pop rock + rock ~ alternative, pop punk
  k-pop = kpop, korean pop ~ dance pop, r&b
  j-pop = jpop, city pop ~ synth pop, funk
  latin pop + latin ~ reggaeton, dance pop
  vocal pop = traditional pop, crooner ~ vocal jazz
  singer-songwriter = singer songwriter, acoustic pop ~ folk, indie folk
rock = rock music, rock and roll ~ blues, pop, metal
  classic rock = 70s rock, arena rock ~ blues rock, hard rock
  hard rock ~ metal, classic rock
  blues rock + blues ~ southern rock
  southern rock ~ country rock, blues rock
  soft rock = yacht rock ~ pop rock, singer-songwriter
  psychedelic rock = psych rock, psychedelic ~ shoegaze, progressive rock
  progressive rock = prog rock, prog ~ jazz fusion, progressive metal
  garage rock ~ punk, indie rock
  folk rock + folk ~ country rock, singer-songwriter
  rap rock + hip hop ~ nu metal, rap metal
  rockabilly = rock n roll ~ country, swing
  math rock ~ progressive rock, midwest emo
  post-rock = post rock ~ ambient, shoegaze
  new wave ~ post-punk, synth pop
  christian rock ~ worship, alternative
alternative = alternative rock, alt rock, alt ~ indie, grunge, pop rock
  grunge ~ hard rock, punk
  post-punk = post punk ~ goth, new wave
  goth = gothic, gothic rock, darkwave, dark wave ~ post-punk, industrial
  trip hop = trip-hop, triphop + electronic ~ lo-fi, downtempo, abstract hip hop
indie = indie music ~ alternative, indie folk
  indie rock + rock ~ alternative, garage rock
  indie folk + folk ~ singer-songwriter, dream pop
shoegaze = shoe gaze, nu gaze ~ dream pop, post-rock, alternative
punk = punk rock ~ hardcore punk, garage rock, alternative
  pop punk = pop-punk ~ emo, pop rock
  hardcore punk = hardcore ~ metalcore, punk rap
  ska punk + ska ~ pop punk
  folk punk + folk ~ singer-songwriter
emo = emo rock ~ pop punk, emo rap, alternative
  midwest emo ~ math rock, indie rock
  screamo ~ hardcore punk, metalcore
metal = heavy metal, metal music ~ hard rock, punk
  thrash metal = thrash ~ hardcore punk
  death metal = technical death metal ~ black metal, deathcore
  black metal ~ death metal, post-rock
  doom metal = doom, sludge, stoner metal ~ psychedelic rock, goth
  power metal ~ classic rock, symphonic metal
  symphonic metal + classical ~ power metal, opera
  progressive metal = prog metal, djent ~ progressive rock, metalcore
  metalcore = metal core ~ hardcore punk, screamo
    deathcore ~ death metal
  nu metal = nu-metal, numetal ~ rap metal, alternative
  rap metal + hip hop ~ nu metal, hardcore hip hop
  industrial metal ~ industrial
country = country music ~ folk, blues, southern rock
  classic country = old country, honky tonk, traditional country ~ bluegrass
  outlaw country ~ southern rock, blues
  country pop + pop ~ pop rock
  country rock + rock ~ southern rock, folk rock
  bro country = modern country ~ country rap, country pop
  red dirt = texas country ~ outlaw country, americana
  americana = alt country, alt-country, roots ~ folk, blues
folk = folk music ~ country, singer-songwriter, celtic
  contemporary folk = acoustic folk ~ indie folk
  celtic = irish folk, scottish folk ~ bluegrass
  sea shanty = shanty ~ celtic, choral
  balkan = klezmer ~ swing
bluegrass = blue grass, newgrass ~ country, folk, americana
classical = classical music, orchestral ~ opera, film score, choral
  baroque ~ choral
  romantic era ~ film score
  minimalism = modern classical, neoclassical, contemporary classical ~ ambient, film score
  chamber music = string quartet ~ baroque
  piano solo = solo piano ~ minimalism, ambient
  choral = choir, a cappella choir ~ traditional gospel, opera
  film score = soundtrack, cinematic, trailer music, score ~ ambient, minimalism
opera = operatic ~ classical, musical theatre
  musical theatre = musical theater, broadway, show tunes ~ vocal pop
reggae = reggae music ~ dub, dancehall, ska, soul
  roots reggae ~ dub
  dub ~ dubstep, ambient, trip hop
  lovers rock ~ slow jam
  ska ~ ska punk, swing
  rocksteady ~ soul, ska
dancehall = dance hall, bashment ~ reggae, soca, afrobeats, reggaeton
afrobeats = afrobeat, afro beats, afropop, afro pop ~ dancehall, amapiano, r&b
  amapiano + house ~ gqom, deep house
  afro house = afrohouse + house ~ deep house, amapiano
  afro soul = afro r&b, alte, alté + r&b ~ neo soul
  highlife ~ afro soul, funk
  gqom ~ amapiano, techno
  kizomba ~ zouk, slow jam
latin = latin music, latino ~ dancehall, dance pop
  reggaeton = regueton, perreo ~ dancehall, latin trap
  salsa ~ latin jazz, merengue
  bachata ~ slow jam, latin pop
  merengue ~ salsa, soca
  cumbia ~ reggaeton, regional mexican
  corridos = corridos tumbados, narcocorrido + regional mexican ~ trap, folk
  regional mexican = banda, norteno, norteño, mariachi, ranchera ~ country, cumbia
  bossa nova = bossa ~ cool jazz, samba
  samba = pagode ~ bossa nova, baile funk
  baile funk = funk carioca, brazilian funk, favela funk ~ drift phonk, club
  dembow ~ reggaeton, dancehall
  flamenco ~ folk
  tango ~ classical
caribbean = west indian ~ dancehall, soca
  soca = calypso ~ dancehall, afrobeats
  zouk = kompa, compas ~ kizomba
south asian = desi, indian ~ punjabi, bollywood
  bollywood = filmi ~ latin pop, dance pop
  punjabi = bhangra, punjabi pop ~ desi hip hop, dance pop
  hindustani = carnatic, raga, indian classical ~ ambient, classical
  qawwali = sufi ~ hindustani, choral
middle eastern = arabic, arab, khaleeji, rai, raï, persian ~ flamenco, south asian
east asian = chinese traditional, japanese traditional, korean traditional ~ film score, ambient
electronic = electronica, edm, electronic music ~ house, pop, ambient
  electro = electro house ~ house, boogie
  dubstep = brostep, riddim ~ dub, drum and bass, trap
  future bass = melodic bass, wave ~ dubstep, dream pop
  edm trap = festival trap ~ trap, dubstep
  uk garage = ukg, garage, 2-step, 2 step, speed garage ~ grime, house, r&b
  breakbeat = breaks, big beat ~ drum and bass, hip hop
  synthwave = retrowave, outrun ~ synth pop, film score
  vaporwave = future funk ~ lo-fi, j-pop
  idm = braindance, glitch ~ ambient, breakbeat
  hardstyle = hardcore techno, gabber ~ techno, trance
  trance = psytrance, goa ~ techno, progressive house
  downtempo = chillout, chill out, lounge ~ trip hop, ambient, lo-fi
  industrial = ebm ~ techno, goth, industrial metal
  noise = harsh noise, power electronics ~ industrial, free jazz
  chiptune = 8-bit, 8 bit, 8bit, chip music ~ hyperpop
house = house music + electronic ~ disco, techno, uk garage
  deep house ~ soul, amapiano
  tech house ~ techno
  progressive house ~ trance, dance pop
  slap house = bass house, future house ~ dance pop, dubstep
techno = techno music + electronic ~ house, trance, industrial
  minimal techno = minimal ~ dub, ambient
drum and bass = dnb, d&b, drum & bass, drum n bass, jungle + electronic ~ dubstep, breakbeat, grime
  liquid drum and bass = liquid dnb, liquid ~ neo soul, ambient
ambient = ambient music, drone + electronic ~ downtempo, minimalism, post-rock
  dark ambient ~ film score, industrial
  meditation = healing, new age, sleep music ~ piano solo
`;

/** Two lists in one, as people were always asked: the way it is written, and what it is about. */
const WRITING = `
#way The way it's written
lyrical = bars, lyricism ~ wordplay, punchlines
wordplay = double meaning, double entendre, puns ~ lyrical, punchlines
punchlines = punchline rap ~ battle, funny
storytelling = story, narrative, story telling ~ personal, concept
concept = concept song, character ~ storytelling
freestyle = off the dome, off top ~ lyrical
battle = battle rap, diss, diss track ~ punchlines, confidence
spoken word = poetry, poem, slam ~ abstract, conscious
abstract = stream of consciousness, surreal ~ spoken word
catchy = hook driven, anthem, singalong, sing-along ~ party
chant = call and response, crowd chant ~ catchy, worship words
raw = unfiltered, honest ~ personal, street
#about What it's about
personal = real life, my life, introspective, autobiographical ~ struggle, growing up
struggle = hard times, pain ~ personal, overcoming
overcoming = motivation, motivational, inspirational, uplifting, resilience ~ struggle, hope
hustle = grind, ambition, come up, work ~ money, overcoming
money = wealth, flexing, luxury, flex ~ hustle, confidence
confidence = braggadocio, boasting, swagger, self love, self-love ~ money, battle
street = street life, hood, block, gangsta ~ hustle, survival
survival ~ street, struggle
conscious = social, social commentary, aware ~ protest, society
society = politics, political, system ~ conscious, protest
protest = resistance, justice, freedom ~ conscious, society
history = heritage, roots story, culture ~ conscious
community = unity, togetherness ~ hope, celebration
love = romance, love song, in love ~ desire, heartbreak
desire = sensual, sexy, seduction, attraction ~ love, party
heartbreak = breakup, break up, lost love, ex ~ love, loneliness
trust = betrayal, fake friends, loyalty ~ friendship, street
friendship = friends, brotherhood, sisterhood ~ community, trust
family = mother, father, parents, children, parenthood ~ personal, home
home = hometown, my city, city, neighborhood ~ family, street
growing up = childhood, youth, coming of age, nostalgia ~ family, personal
loss = grief, tribute, rip, in memory, remembrance ~ loneliness, faith
loneliness = alone, isolation ~ heartbreak, inner life
inner life = mental health, anxiety, thoughts, overthinking, self reflection ~ personal, loneliness
healing words = recovery, letting go, forgiveness, growth ~ hope, overcoming
hope = optimism, better days ~ overcoming, faith
gratitude = thankful, blessings ~ faith, celebration
christian = jesus, christian faith, bible ~ worship words, faith
worship words = praise words, worship lyrics ~ christian, gratitude
faith = god, religion, prayer, belief ~ christian, spiritual
spiritual = spirituality, soul searching, ancestors, universe ~ faith, philosophy
philosophy = existential, meaning of life, big questions, mystic ~ spiritual, abstract
party = turn up, night out, club night, drinking ~ celebration, dancing
dancing = dance, dance floor ~ party
celebration = victory, winning, birthday, holiday, christmas ~ party, gratitude
summer = sunshine, beach, vacation ~ party, travel
night = late night, nighttime, midnight ~ loneliness, desire
travel = road, on the road, highway, journey ~ cars, freedom words
cars = driving songs, whips ~ travel, money
freedom words = escape, running away, independence ~ travel, hope
nature = earth, ocean, seasons ~ spiritual
space = cosmos, sci-fi, science fiction, future ~ philosophy, fantasy
fantasy = mythology, magic, legend ~ space, storytelling
dark tales = horror, murder ballad, villain ~ battle, fantasy
funny = comedy, humor, humour, parody, satire ~ punchlines
games = gaming, video games, anime ~ fantasy, funny
sports = sport, basketball, football ~ confidence, overcoming
music itself = about music, being an artist, the industry ~ hustle, personal
`;

const MOOD = `
#dark Dark
dark = sinister, evil, ominous ~ tense, cold, mysterious
tense = suspenseful, nervous, anxious ~ dark, aggressive
aggressive = angry, hard, violent, rowdy ~ intense, dark, defiant
gritty = grimy, dirty ~ dark, defiant
cold = icy, detached ~ dark, lonely
eerie = haunting, creepy, spooky ~ mysterious, dark
#low Low and soft
sad = melancholy, melancholic, sorrowful, blue ~ lonely, bittersweet
lonely = isolated ~ sad, cold
bittersweet = wistful, longing, yearning ~ nostalgic, sad
nostalgic = throwback, retro feel ~ bittersweet, warm
vulnerable = tender, fragile, intimate ~ romantic, sad
#calm Calm
calm = chill, relaxed, laid back, laid-back, mellow, peaceful ~ warm, dreamy
dreamy = hazy, floating, ethereal, spacey ~ calm, hypnotic
hypnotic = trance-like, repetitive feel, meditative ~ dreamy, mysterious
mysterious = enigmatic, mystical ~ eerie, dreamy
reflective = thoughtful, contemplative, pensive ~ calm, bittersweet
#warm Warm
warm = soulful feel, cozy, comforting ~ calm, romantic
romantic = loving, passionate ~ sensual, warm
sensual = sexy feel, sultry, smooth ~ romantic, calm
hopeful = uplifting feel, optimistic, inspiring ~ triumphant, warm
reverent = sacred, holy, prayerful, solemn ~ hopeful, reflective
#bright Bright
happy = joyful, cheerful, sunny, feel good, feel-good ~ playful, carefree
playful = fun, bouncy, quirky, silly ~ happy, carefree
carefree = breezy, easygoing ~ happy, calm
euphoric = ecstatic, blissful ~ triumphant, happy
groovy = funky feel ~ playful, sensual
#high Strong
triumphant = victorious, epic, heroic, anthemic ~ hopeful, confident
confident = cocky, bossy, swaggering ~ triumphant, defiant
defiant = rebellious ~ aggressive, confident
intense = powerful, dramatic, cinematic feel ~ aggressive, triumphant
hype = energetic, wild, turnt, lit ~ aggressive, euphoric
`;

const MOMENT = `
workout = gym, training, lifting ~ hype up, running
running = jogging ~ workout
hype up = pregame, pre-game, warm up ~ workout, party time
party time = house party ~ dance floor, hype up
dance floor = club floor ~ party time
driving = car, road trip, cruising ~ late night drive
late night drive = night drive ~ driving, late night
late night = after hours ~ late night drive, winding down
winding down = unwind, relaxing ~ sleep, late night
sleep = falling asleep, bedtime ~ winding down, meditating
meditating = yoga, prayer time, stillness ~ sleep, winding down
focus = studying, study, work music, reading, coding ~ creating
creating = writing music, painting, drawing ~ focus
gaming = game session ~ hype up, focus
cooking = kitchen, cleaning, chores ~ morning
morning = waking up, sunrise, coffee ~ cooking
outdoors = walking, walk, hiking, bbq, cookout ~ driving, morning
date night = romance time ~ late night
getting through it = crying, healing time, bad day ~ winding down
`;

const VOICE = `
#who Whose voice
rapped = rapping, rap vocal, emcee ~ half sung
sung = singing, singer, vocals ~ half sung
half sung = melodic flow, sing-rap, singing and rapping ~ rapped, sung
spoken = talking, narration, spoken word ~ whispered
instrumental = no vocals, no voice, beat only
duet = two voices, back and forth ~ group vocal
group vocal = crew vocals, posse cut, gang vocals ~ choir vocal
choir vocal = choir voices, gospel choir ~ stacked harmonies
a cappella = acapella, voice only ~ stacked harmonies
#how How it's delivered
laid-back delivery = behind the beat, lazy flow ~ conversational
conversational = talk flow ~ laid-back delivery
aggressive delivery = hard delivery, angry vocal ~ shouted
shouted = yelling, hollering ~ screamed
screamed = screaming, growled, harsh vocals ~ shouted
whispered = whisper, asmr ~ breathy
breathy = airy vocal, soft vocal ~ falsetto
falsetto = head voice, high voice ~ breathy
belted = powerhouse, big voice, belting ~ gospel runs
gospel runs = runs, riffs, melisma ~ belted
raspy = gravelly, gritty vocal, hoarse ~ deep voice
deep voice = low voice, baritone, bass voice ~ raspy
smooth vocal = silky ~ breathy
deadpan = monotone, flat delivery ~ conversational
operatic vocal = opera voice, classical voice ~ belted
#cadence Flow and cadence
fast flow = double time flow, chopping, rapid fire ~ triplet flow
triplet flow = migos flow, triplets ~ fast flow
slow flow = patient flow ~ laid-back delivery
off-beat flow = offbeat, loose flow ~ conversational
choppy flow = staccato, staggered flow ~ pocket flow
pocket flow = in the pocket, tight flow ~ choppy flow
switching flows = flow switch, changing cadence ~ fast flow
#made How the voice is made up
auto-tune = autotune, auto tune, tuned vocal, t-pain ~ vocoder
vocoder = talkbox, talk box, robot voice ~ auto-tune
stacked harmonies = harmonies, layered vocals ~ choir vocal
ad-libs = ad libs, adlibs ~ group vocal
vocal chops = chopped vocals, vocal samples ~ pitched vocal
pitched vocal = chipmunk vocal, pitched up, pitched down ~ vocal chops
dry vocal = no effects, close mic ~ conversational
washed-out vocal = reverb vocal, drowned vocal ~ breathy
`;

const INSTRUMENT = `
#drums Drums
808 = 808s, 808 bass, sub 808 ~ sub bass
drum machine = 909, 808 kit, programmed drums ~ trap hats
trap hats = hi-hat rolls, hat rolls, rolling hats ~ drum machine
live drums = drum kit, real drums, acoustic drums ~ breakbeat drums
breakbeat drums = drum break, chopped break, sampled drums ~ live drums
percussion = congas, bongos, shakers, hand drums, djembe ~ live drums
claps = clap, handclaps, snaps ~ percussion
log drum ~ percussion
tabla = dhol ~ percussion
steel drum = steelpan, steel pan ~ percussion
no drums = drumless ~ piano
#bass Bass
sub bass = deep bass ~ 808
bass guitar = electric bass, slap bass ~ upright bass
upright bass = double bass, standup bass ~ bass guitar
synth bass = reese, acid bass, wobble ~ sub bass
#keys Keys
piano = grand piano, upright piano ~ electric piano
electric piano = rhodes, wurlitzer, keys ~ organ
organ = hammond, church organ, b3 ~ electric piano
harpsichord = clavinet ~ piano
accordion = bandoneon ~ harmonica
bells = music box, glockenspiel, chimes, celesta ~ mallets
mallets = marimba, vibraphone, xylophone, kalimba ~ bells
#guitar Guitar and strings
acoustic guitar = nylon guitar, spanish guitar ~ electric guitar
electric guitar = guitar, clean guitar ~ distorted guitar
distorted guitar = heavy guitar, power chords ~ electric guitar
slide guitar = pedal steel, lap steel, steel guitar ~ acoustic guitar
banjo ~ mandolin
mandolin = ukulele, bouzouki ~ banjo
sitar = oud, sarod ~ harp
harp = kora ~ strings
strings = string section, orchestra, orchestral strings ~ violin
violin = fiddle ~ cello
cello = viola ~ violin
#winds Brass and winds
brass = horns, horn section ~ trumpet
trumpet = trombone ~ brass
saxophone = sax ~ trumpet
flute = recorder, pan flute, shakuhachi ~ woodwinds
woodwinds = clarinet, oboe, bassoon ~ flute
harmonica = mouth organ ~ accordion
bagpipes = uilleann pipes ~ woodwinds
#synth Synths and samples
synth lead = lead synth ~ plucks
synth pad = pads, pad, atmosphere pad ~ strings
plucks = pluck, arp, arpeggio ~ synth lead
choir sound = choir pad, voices pad ~ synth pad
sampled record = sample, samples, sample based, soul loop ~ live drums
turntables = scratching, scratches, dj cuts ~ sampled record
field recording = nature sounds, rain, street noise, foley ~ sampled record
beatboxing = beatbox ~ claps
`;

const PRODUCTION = `
#sound The way it sounds
polished = clean, studio quality, crisp ~ loud and full
raw recording = home recording, demo, rough ~ lo-fi sound
lo-fi sound = tape, dusty, warm tape, cassette ~ vinyl crackle
vinyl crackle = vinyl, crackle ~ lo-fi sound
distorted = clipped, blown out, saturated ~ loud and full
loud and full = wall of sound, dense, maximal ~ polished
stripped down = minimal arrangement, sparse, bare ~ live take
spacious = reverb heavy, wide, atmospheric ~ stripped down
heavy bass = bass heavy, bass boosted, sub heavy ~ distorted
bright sound = shiny, airy ~ polished
#made How it was made
live take = live, one take, live recording, unplugged ~ raw recording
sample based production = sampling, flipped sample ~ lo-fi sound
band = full band, live band ~ live take
in the box = laptop, daw, programmed ~ polished
slowed and reverb = slowed reverb, slowed ~ spacious
sped up = nightcore ~ bright sound
beat switch = beat change, switch up ~ in the box
remix = flip, bootleg ~ sample based production
cover = cover version ~ band
`;

const RHYTHM = `
#pulse The pulse
half time = half-time ~ slow groove
double time = double-time ~ driving beat
four on the floor = four-on-the-floor, 4 on the floor ~ driving beat
slow groove = slow, ballad ~ half time
driving beat = uptempo, fast, up-tempo ~ four on the floor
no beat = beatless, free time ~ slow groove
#feel The feel
swung = swing feel, shuffle, shuffled ~ triplet feel
straight = on the grid, quantized ~ driving beat
triplet feel = 12/8 feel, triplets feel ~ swung
syncopated = off-beat, offbeat accents, broken beat ~ bouncy
bouncy = bounce feel ~ syncopated
laid-back groove = behind the beat groove, drunken drums, dilla feel ~ swung
polyrhythm = polyrhythmic, cross rhythm ~ syncopated
dembow rhythm = reggaeton rhythm ~ syncopated
one drop = reggae rhythm, skank ~ laid-back groove
clave = son clave, bossa clave ~ syncopated
odd meter = odd time, changing meter ~ polyrhythm
`;

const STRUCTURE = `
verse and hook = verse chorus, verse-chorus, standard structure
hook first = starts with the hook ~ verse and hook
no hook = straight bars, one verse ~ long verses
long verses ~ no hook
bridge = has a bridge, middle eight ~ verse and hook
pre-hook = pre-chorus, prechorus ~ verse and hook
build and drop = drop, build up ~ long intro
long intro = slow build ~ build and drop
two parts = two songs in one, part 1 and 2 ~ through-composed
through-composed = no repeats, one long arc ~ two parts
loop based = one loop, looped ~ no hook
solo section = solo, instrumental break ~ bridge
short song = interlude, skit, under two minutes ~ no hook
fade out = fades ~ loop based
`;

const LANGUAGE = `
english; spanish = español, espanol; french = français, francais; portuguese = português, portugues; german = deutsch; italian = italiano; dutch = nederlands; russian; ukrainian; polish = polski; romanian; greek; turkish = türkçe; arabic words = arabic language; hebrew; farsi; hindi; punjabi words = punjabi language; urdu; bengali; tamil; telugu; mandarin = chinese; cantonese; japanese; korean; vietnamese; thai; tagalog = filipino; indonesian = malay; swahili; yoruba; igbo; hausa; zulu; xhosa; amharic; somali; haitian creole = kreyol, kreyòl; jamaican patois = patois, patwa; pidgin = nigerian pidgin; swedish; norwegian; danish; finnish; czech; hungarian; serbian = croatian, bosnian; irish; welsh; hawaiian; navajo = diné; sign language = asl; latin words; made-up language = gibberish, scatting; more than one language = bilingual, spanglish, multilingual
`;

/** What a song can be asked: its lists, how many of each an artist may name, how much each says about two songs being alike. */
export const FACETS = {
  sound: { name: 'How does it sound?', text: SOUND, most: 4, weight: 1.5 },
  writing: { name: 'What kind of writing is it?', text: WRITING, most: 4, weight: 0.45 },
  mood: { name: 'How does it feel?', text: MOOD, most: 3, weight: 0.75 },
  moment: { name: 'When would you play it?', text: MOMENT, most: 3, weight: 0.35 },
  voice: { name: 'What is the voice like?', text: VOICE, most: 5, weight: 0.5 },
  instrument: { name: 'What is in it?', text: INSTRUMENT, most: 6, weight: 0.45 },
  production: { name: 'How is it made?', text: PRODUCTION, most: 4, weight: 0.4 },
  rhythm: { name: 'How does it move?', text: RHYTHM, most: 3, weight: 0.4 },
  structure: { name: 'How is it built?', text: STRUCTURE, most: 3, weight: 0.1 },
  language: { name: 'What language is it in?', text: LANGUAGE, most: 3, weight: 0.3 },
};

const split = (s) => s.split(',').map((x) => styleKey(x)).filter(Boolean);
function read(facet, text) {
  const terms = new Map(), groups = [], under = [];
  let group = null;
  for (const raw of text.split(facet === 'language' ? /[;\n]/ : '\n')) {
    if (!raw.trim()) continue;
    if (raw.startsWith('#')) { const [, id, name] = /^#(\w+) (.+)$/.exec(raw); group = { id, name, terms: [] }; groups.push(group); continue; }
    const depth = facet === 'language' ? 0 : raw.search(/\S/) / 2;
    const [, name, rest] = /^(.*?)(?=\s[=+~]\s|$)(.*)$/.exec(raw.trim());
    const part = (mark) => split((rest.match(new RegExp(`\\s\\${mark}\\s([^=+~]*)`)) || [])[1] || '');
    const key = styleKey(name);
    under.length = depth;
    const t = { key, facet, up: [...(depth ? [under[depth - 1]] : []), ...part('+')], also: part('='), near: part('~'), group: group?.id ?? null, depth };
    under[depth] = key;
    if (terms.has(key)) throw new Error(`${facet}: ${key} is there twice`);
    terms.set(key, t);
    if (group) group.terms.push(key);
  }
  // Without groups of its own, a list goes by what stands furthest out.
  if (!groups.length && [...terms.values()].some((t) => t.depth)) {
    for (const t of terms.values()) if (!t.depth) groups.push({ id: t.key, name: t.key, terms: [t.key] }); else groups.at(-1).terms.push(t.key);
  }
  return { terms, groups };
}

export const LISTS = Object.fromEntries(Object.entries(FACETS).map(([f, x]) => [f, read(f, x.text)]));
/** Every other way to say something, to the word for it. */
const SAID = Object.fromEntries(Object.entries(LISTS).map(([f, { terms }]) => {
  const all = new Map();
  for (const t of terms.values()) for (const a of t.also) if (!terms.has(a) && !all.has(a)) all.set(a, t.key);
  return [f, all];
}));
const bare = (s) => s.replace(/[^\p{L}\p{N}]+/gu, '');
const BARE = Object.fromEntries(Object.entries(LISTS).map(([f, { terms }]) => [f, new Map([...[...SAID[f]].reverse(), ...[...terms.keys()].map((k) => [k, k])].map(([s, k]) => [bare(s), k]))]));

/** The word Deivox has for [text] in a list, or null where it has none. */
export function known(facet, text) {
  const k = styleKey(text), l = LISTS[facet];
  if (!l || !k) return null;
  return l.terms.has(k) ? k : SAID[facet].get(k) ?? (bare(k).length > 2 ? BARE[facet].get(bare(k)) : null) ?? null;
}
/** The word for it, or what was typed. */
export const canon = (facet, text) => known(facet, text) ?? styleKey(text);
export const termOf = (facet, key) => LISTS[facet]?.terms.get(key) ?? null;

/** A word and everything it belongs to, nearest first: [[key, steps]]. */
export function upward(facet, key) {
  const out = new Map([[key, 0]]);
  for (const [k, n] of out) for (const u of termOf(facet, k)?.up ?? []) if (!out.has(u)) out.set(u, n + 1);
  return [...out];
}
const KIN = new Map();
for (const [f, { terms }] of Object.entries(LISTS)) for (const t of terms.values()) for (const n of t.near) {
  // A neighbour is one both ways, whoever says so.
  for (const [a, b] of [[t.key, n], [n, t.key]]) { const k = `${f}:${a}`; if (!KIN.has(k)) KIN.set(k, new Set()); if (a !== b) KIN.get(k).add(b); }
}
export const neighbours = (facet, key) => [...(KIN.get(`${facet}:${key}`) ?? [])];
/** What stands right under a word. */
export const below = (facet, key) => [...LISTS[facet].terms.values()].filter((t) => t.up.includes(key)).map((t) => t.key);
/** The families of a sound: what it belongs to that belongs to nothing. */
export const familiesOf = (key) => upward('sound', key).map(([k]) => k).filter((k) => termOf('sound', k) && !termOf('sound', k).up.length);
