// Every title there is, as data: a new one is a line here, and needs code only
// when it counts something nothing counts yet. What a title looks like comes
// from here as well, icon and all, so that an app from before a title was made
// can still draw it.
//
// kind decides the shape: staff a shield, ambassador a hexagon, year a medal
// with a scalloped edge, everything else a circle. Nothing is told apart by
// colour alone.

const FAMILY = { music: '#C3B9FF', together: '#FFA183', helping: '#86DDA0', showing: '#8CC8FF', hidden: '#FF9AD6' };
const GOLD = '#EDBB5F';

export const TITLES = [
  // Who runs the place, who helps, who was here first
  { id: 'admin', name: 'Admin', kind: 'staff', icon: 'admin', color: '#F4F6FF', what: 'Runs Deivox' },
  { id: 'mod', name: 'Mod', kind: 'staff', icon: 'mod', color: '#55D4E6', what: 'Keeps Deivox clean and picks what is worth hearing' },
  { id: 'ambassador', name: 'Ambassador', kind: 'ambassador', icon: 'ambassador', color: '#A496FF', what: 'Judges well, or brought people who stayed' },
  { id: 'founder', name: 'Founder', kind: 'founder', icon: 'founder', color: '#D98B5F', what: 'Was here before the doors opened' },

  // Once a year, with the year, for good
  { id: 'lyricist_year', name: 'Lyricist of the Year', kind: 'year', icon: 'lyricist', color: GOLD, enamel: '#33206E', what: 'The best writing of the year' },
  { id: 'vocalist_year', name: 'Vocalist of the Year', kind: 'year', icon: 'vocalist', color: GOLD, enamel: '#6E1F47', what: 'The best voice of the year' },
  { id: 'rapper_year', name: 'Rapper of the Year', kind: 'year', icon: 'rapper', color: GOLD, enamel: '#6B141F', what: 'The best rapper of the year' },
  { id: 'cypher_year', name: 'Cypher of the Year', kind: 'year', icon: 'cypher', color: GOLD, enamel: '#0D4F52', what: 'Everyone with a verse on the cypher of the year' },
  { id: 'song_year', name: 'Song of the Year', kind: 'year', icon: 'song', color: GOLD, enamel: '#16204F', what: 'The song of the year' },
  { id: 'wild_year', name: 'Wild Card of the Year', kind: 'year', icon: 'wild', color: GOLD, enamel: '#134A2D', what: 'What nobody saw coming' },
  { id: 'nominee', name: 'Award Nominee', kind: 'nominee', icon: 'nominee', color: GOLD, what: 'Up for an award of the year' },

  // Every week
  { id: 'lyricist_week', name: 'Lyricist of the Week', kind: 'week', icon: 'trophy', color: GOLD, what: 'The best writing of the week' },
  { id: 'rap_week', name: 'Rap of the Week', kind: 'week', icon: 'trophy', color: GOLD, what: 'The best rap of the week' },
  { id: 'vocal_week', name: 'Vocal of the Week', kind: 'week', icon: 'trophy', color: GOLD, what: 'The best vocal of the week' },
  { id: 'wild_week', name: 'Wild Card of the Week', kind: 'week', icon: 'trophy', color: GOLD, what: 'What nobody saw coming this week' },
  { id: 'weekly_winner', name: 'Weekly Winner', kind: 'week', icon: 'trophy', color: GOLD, what: 'Won a week' },
  { id: 'encore', name: 'Encore', kind: 'week', icon: 'encore', color: GOLD, what: 'Won a week, and then another' },
  { id: 'beta_champ', name: 'Beta Champ', kind: 'week', icon: 'trophy', color: GOLD, what: 'Won the opening round' },
  { id: 'beta_finalist', name: 'Beta Finalist', kind: 'week', icon: 'medal', color: GOLD, what: 'Runner-up in the opening round' },

  // What people unlock by making music here
  { id: 'fresh_press', name: 'Fresh Press', kind: 'unlock', family: 'music', icon: 'press', what: 'A first song that 3 people heard to the end' },
  { id: 'ten_flows', name: 'Ten Flows Down', kind: 'unlock', family: 'music', icon: 'flows', what: '10 songs that people heard to the end' },
  { id: 'deep_catalog', name: 'Deep Catalog', kind: 'unlock', family: 'music', icon: 'deep', what: '25 songs that people heard to the end' },
  { id: 'buzzing', name: 'Buzzing', kind: 'unlock', family: 'music', icon: 'buzz', what: 'One song that 10 people heard to the end' },
  { id: 'heatwave', name: 'Heatwave', kind: 'unlock', family: 'music', icon: 'heat', what: 'One song that 50 people heard to the end' },
  { id: 'pen_game', name: 'Pen Game', kind: 'unlock', family: 'music', icon: 'pen', what: 'Judges marked the bars 8 or better on 3 songs' },
  { id: 'goosebumps', name: 'Goosebumps', kind: 'unlock', family: 'music', icon: 'goose', what: 'Judges marked the voice 8 or better on 3 sung songs' },
  { id: 'no_skips', name: 'No Skips', kind: 'unlock', family: 'music', icon: 'noskips', what: '5 songs in a row rated 7 or better' },
  { id: 'beat_smith', name: 'Beat Smith', kind: 'unlock', family: 'music', icon: 'smith', what: '5 artists put songs out on your beats' },

  // Together, and against each other
  { id: 'stepped_up', name: 'Stepped Up', kind: 'unlock', family: 'together', icon: 'stepped', what: 'A first battle, fought to the end' },
  { id: 'battle_bars', name: 'Battle Bars', kind: 'unlock', family: 'together', icon: 'bars', what: '10 battles' },
  { id: 'first_w', name: 'First W', kind: 'unlock', family: 'together', icon: 'first', what: 'A first win' },
  { id: 'heavy_hitter', name: 'Heavy Hitter', kind: 'unlock', family: 'together', icon: 'heavy', what: '10 wins' },
  { id: 'cypher_spitter', name: 'Cypher Spitter', kind: 'unlock', family: 'together', icon: 'rapper', what: 'A verse on a cypher that came out' },
  { id: 'ringleader', name: 'Ringleader', kind: 'unlock', family: 'together', icon: 'ring', what: 'Hosted 3 cyphers with 4 people or more' },
  { id: 'locked_in', name: 'Locked In', kind: 'unlock', family: 'together', icon: 'locked', what: 'A first song made with somebody' },

  // Helping
  { id: 'all_ears', name: 'All Ears', kind: 'unlock', family: 'helping', icon: 'ears', what: '10 useful reviews' },
  { id: 'trained_ears', name: 'Trained Ears', kind: 'unlock', family: 'helping', icon: 'trained', what: '50 useful reviews' },
  { id: 'feedback_royalty', name: 'Feedback Royalty', kind: 'unlock', family: 'helping', icon: 'royal', what: '15 reviews that 5 artists called helpful' },
  { id: 'crate_digger', name: 'Crate Digger', kind: 'unlock', family: 'helping', icon: 'crate', what: 'Heard songs by 25 artists to the end' },
  { id: 'plug', name: 'Plug', kind: 'unlock', family: 'helping', icon: 'plug', what: 'Brought 3 people who posted a song and stayed' },

  // Showing up
  { id: 'clockwork', name: 'Clockwork', kind: 'unlock', family: 'showing', icon: 'clock', what: 'Here every week for 4 weeks' },
  { id: 'house_band', name: 'House Band', kind: 'unlock', family: 'showing', icon: 'band', what: 'Here every week for half a year' },

  // Nobody is told how, only how many of these there are
  { id: 'night_shift', name: 'Night Shift', kind: 'unlock', family: 'hidden', icon: 'moon', what: 'Posted 3 songs in the middle of the night' },
  { id: 'underdog', name: 'Underdog', kind: 'unlock', family: 'hidden', icon: 'dog', what: 'Beat somebody from the top 10 without being in it' },
  { id: 'run_it_back', name: 'Run It Back', kind: 'unlock', family: 'hidden', icon: 'back', what: 'Lost, asked for a rematch and won' },
  { id: 'called_it', name: 'Called It', kind: 'unlock', family: 'hidden', icon: 'eye', what: 'Liked a song before it won' },
];

// Icons on a 24 by 24 grid: Lucide's (ISC licence, see LICENSES.txt), each in one line.
const ICONS = {
  admin: 'M2 21l9.6-9.6M7.5 15.5l2.3 2.3a1 1 0 0 1 0 1.4l-2.1 2.1a1 1 0 0 1-1.4 0L4 19M10 7.5a5.5 5.5 0 1 0 11 0a5.5 5.5 0 1 0 -11 0',
  mod: 'M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z',
  ambassador: 'M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.12 2.12 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.12 2.12 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.12 2.12 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.12 2.12 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.12 2.12 0 0 0 1.597-1.16z',
  founder: 'M4 22V4a1 1 0 0 1 .4-.8A6 6 0 0 1 8 2c3 0 5 2 7.333 2q2 0 3.067-.8A1 1 0 0 1 20 4v10a1 1 0 0 1-.4.8A6 6 0 0 1 16 16c-3 0-5-2-8-2a6 6 0 0 0-4 1.528',
  trophy: 'M10 14.66V17a1 1 0 0 1-1 1 2 2 0 0 0-2 2v2M14 14.66V17a1 1 0 0 0 1 1 2 2 0 0 1 2 2v2M17.916 10H19.5A2.5 2.5 0 0 0 22 7.5V5a1 1 0 0 0-1-1h-3M4 22h16M6 9a6 6 0 0 0 12 0V3a1 1 0 0 0-1-1H7a1 1 0 0 0-1 1zM6.084 10H4.5A2.5 2.5 0 0 1 2 7.5V5a1 1 0 0 1 1-1h3',
  lyricist: 'M14.086 18.412A2 2 0 0 1 12.67 19H5v-7.672a2 2 0 0 1 .586-1.414L11.75 3.75a6 6 0 1 1 8.49 8.49zM16 8 2 22M17.488 15H9',
  vocalist: 'M11 7.601l-5.994 8.19a1 1 0 0 0 .1 1.298l.817.818a1 1 0 0 0 1.314.087L15.09 12M16.5 21.174C15.5 20.5 14.372 20 13 20c-2.058 0-3.928 2.356-6 2s-2.775-3.369-1.5-4.5M11 7a5 5 0 1 0 10 0a5 5 0 1 0 -10 0',
  rapper: 'M12 19v3M19 10v2a7 7 0 0 1-14 0v-2M12 2h0a3 3 0 0 1 3 3v7a3 3 0 0 1 -3 3h-0a3 3 0 0 1 -3 -3v-7a3 3 0 0 1 3 -3',
  cypher: 'M18 21a8 8 0 0 0-16 0M5 8a5 5 0 1 0 10 0a5 5 0 1 0 -10 0M22 20c0-3.37-2-6.5-4-8a5 5 0 0 0-.45-8.3',
  song: 'M21 16V3a1 1 0 0 0-1.28-.96l-10 2.917a1 1 0 0 0-.72.96V19M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M3 19a3 3 0 1 0 6 0a3 3 0 1 0 -6 0',
  wild: 'M12 18v4M2 14.499a5.5 5.5 0 0 0 9.591 3.675.6.6 0 0 1 .818.001A5.5 5.5 0 0 0 22 14.5c0-2.29-1.5-4-3-5.5l-5.492-5.312a2 2 0 0 0-3-.02L5 8.999c-1.5 1.5-3 3.2-3 5.5',
  nominee: 'M15.477 12.89l1.515 8.526a.5.5 0 0 1-.81.47l-3.58-2.687a1 1 0 0 0-1.197 0l-3.586 2.686a.5.5 0 0 1-.81-.469l1.514-8.526M6 8a6 6 0 1 0 12 0a6 6 0 1 0 -12 0',
  medal: 'M7.21 15 2.66 7.14a2 2 0 0 1 .13-2.2L4.4 2.8A2 2 0 0 1 6 2h12a2 2 0 0 1 1.6.8l1.6 2.14a2 2 0 0 1 .14 2.2L16.79 15M11 12 5.12 2.2M13 12l5.88-9.8M8 7h8M7 17a5 5 0 1 0 10 0a5 5 0 1 0 -10 0M12 18v-2h-.5',
  encore: 'M2 9l3-3 3 3M13 18H7a2 2 0 0 1-2-2V6M22 15l-3 3-3-3M11 6h6a2 2 0 0 1 2 2v10',
  press: 'M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0M6 12c0-1.7.7-3.2 1.8-4.2M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M18 12c0 1.7-.7 3.2-1.8 4.2',
  flows: 'M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83zM2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17',
  deep: 'M16 6l4 14M12 6v14M8 8v12M4 4v16',
  buzz: 'M15.914 4a1.5 1.5 0 0 0-2.474-1.561l-9 9A1.5 1.5 0 0 0 5.5 14h4.002a.5.5 0 0 1 .471.666L8.086 20a1.5 1.5 0 0 0 2.475 1.56l9-9A1.5 1.5 0 0 0 18.5 10h-3.997a.5.5 0 0 1-.472-.667z',
  heat: 'M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1-14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4',
  pen: 'M18 13l-.654-4.736a4 4 0 0 0-2.756-3.266l-9.163-2.9a2 2 0 0 0-2.017.493l-.82.819a2 2 0 0 0-.492 2.017l2.9 9.163a4 4 0 0 0 3.266 2.756L13 18M18.648 12.352a1.205 1.205 0 0 1 1.704 0l1.296 1.296a1.205 1.205 0 0 1 0 1.704l-6.296 6.296a1.205 1.205 0 0 1-1.704 0l-1.296-1.296a1.205 1.205 0 0 1 0-1.704zM3 3l6.586 6.586M9 11a2 2 0 1 0 4 0a2 2 0 1 0 -4 0',
  goose: 'M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594zM20 2v4M22 4h-4M2 20a2 2 0 1 0 4 0a2 2 0 1 0 -4 0',
  noskips: 'M18 6 7 17l-5-5M22 10l-7.5 7.5L13 16',
  smith: 'M15 12l-9.373 9.373a1 1 0 0 1-3.001-3L12 9M18 15l4-4M21.5 11.5l-1.914-1.914A2 2 0 0 1 19 8.172v-.344a2 2 0 0 0-.586-1.414l-1.657-1.657A6 6 0 0 0 12.516 3H9l1.243 1.243A6 6 0 0 1 12 8.485V10l2 2h1.172a2 2 0 0 1 1.414.586L18.5 14.5',
  stepped: 'M4 16v-2.38C4 11.5 2.97 10.5 3 8c.03-2.72 1.49-6 4.5-6C9.37 2 10 3.8 10 5.5c0 3.11-2 5.66-2 8.68V16a2 2 0 1 1-4 0M20 20v-2.38c0-2.12 1.03-3.12 1-5.62-.03-2.72-1.49-6-4.5-6C14.63 6 14 7.8 14 9.5c0 3.11 2 5.66 2 8.68V20a2 2 0 1 0 4 0M16 17h4M4 13h4',
  bars: 'M13 19l6-6M14.5 17.5 3.586 6.586A2 2 0 0 1 3 5.172V3h2.172a2 2 0 0 1 1.414.586L17.5 14.5M14.828 6.172l2.586-2.586A2 2 0 0 1 18.828 3H21v2.172a2 2 0 0 1-.586 1.414l-2.586 2.586M16 16l4 4M19 21l2-2M5 14l4 4M5 21l-2-2M7.5 16.5 4 20',
  first: 'M3.85 8.62a4 4 0 0 1 4.78-4.77 4 4 0 0 1 6.74 0 4 4 0 0 1 4.78 4.78 4 4 0 0 1 0 6.74 4 4 0 0 1-4.77 4.78 4 4 0 0 1-6.75 0 4 4 0 0 1-4.78-4.77 4 4 0 0 1 0-6.76M16 9l-5.5 5.5L8 12',
  heavy: 'M17.596 12.768a2 2 0 1 0 2.829-2.829l-1.768-1.767a2 2 0 0 0 2.828-2.829l-2.828-2.828a2 2 0 0 0-2.829 2.828l-1.767-1.768a2 2 0 1 0-2.829 2.829zM2.5 21.5l1.4-1.4M20.1 3.9l1.4-1.4M5.343 21.485a2 2 0 1 0 2.829-2.828l1.767 1.768a2 2 0 1 0 2.829-2.829l-6.364-6.364a2 2 0 1 0-2.829 2.829l1.768 1.767a2 2 0 0 0-2.828 2.829zM9.6 14.4l4.8-4.8',
  ring: 'M11 6a13 13 0 0 0 8.4-2.8A1 1 0 0 1 21 4v12a1 1 0 0 1-1.6.8A13 13 0 0 0 11 14H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM6 14a12 12 0 0 0 2.4 7.2 2 2 0 0 0 3.2-2.4A8 8 0 0 1 10 14M8 6v8',
  locked: 'M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2M7 11V7a5 5 0 0 1 10 0v4',
  ears: 'M6 8.5a6.5 6.5 0 1 1 13 0c0 6-6 6-6 10a3.5 3.5 0 1 1-7 0M15 8.5a2.5 2.5 0 0 0-5 0v1a2 2 0 1 1 0 4',
  trained: 'M3 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a9 9 0 0 1 18 0v7a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3',
  royal: 'M11.562 3.266a.5.5 0 0 1 .876 0L15.39 8.87a1 1 0 0 0 1.516.294L21.183 5.5a.5.5 0 0 1 .798.519l-2.834 10.246a1 1 0 0 1-.956.734H5.81a1 1 0 0 1-.957-.734L2.02 6.02a.5.5 0 0 1 .798-.519l4.276 3.664a1 1 0 0 0 1.516-.294zM5 21h14',
  crate: 'M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2M7 12a5 5 0 1 0 10 0a5 5 0 1 0 -10 0M12 12h.01',
  plug: 'M12 22v-5M15 8V2M17 8a1 1 0 0 1 1 1v4a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4V9a1 1 0 0 1 1-1zM9 8V2',
  clock: 'M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0M12 6v6l4 2',
  band: 'M2 2l8 8M22 2l-8 8M2 9a10 5 0 1 0 20 0a10 5 0 1 0 -20 0M7 13.4v7.9M12 14v8M17 13.4v7.9M2 9v8a10 5 0 0 0 20 0V9',
  moon: 'M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401',
  dog: 'M11.25 16.25h1.5L12 17zM16 14v.5M4.42 11.247A13.2 13.2 0 0 0 4 14.556C4 18.728 7.582 21 12 21s8-2.272 8-6.444a11.7 11.7 0 0 0-.493-3.309M8 14v.5M8.5 8.5c-.384 1.05-1.083 2.028-2.344 2.5-1.931.722-3.576-.297-3.656-1-.113-.994 1.177-6.53 4-7 1.923-.321 3.651.845 3.651 2.235A7.5 7.5 0 0 1 14 5.277c0-1.39 1.844-2.598 3.767-2.277 2.823.47 4.113 6.006 4 7-.08.703-1.725 1.722-3.656 1-1.261-.472-1.855-1.45-2.239-2.5',
  back: 'M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8M3 3v5h5',
  eye: 'M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0',
};

const BY = new Map(TITLES.map((t) => [t.id, t]));
/** What an app or the website needs to draw one: its words, its shape and its colours. [year] goes with the ones that have one. */
export function looks(id, year = null) {
  const t = BY.get(id);
  if (!t) return null;
  return { id, name: t.name, kind: t.kind, color: t.color ?? FAMILY[t.family], icon: ICONS[t.icon], what: t.what, ...(t.enamel && { enamel: t.enamel }), ...(year && { year }) };
}
