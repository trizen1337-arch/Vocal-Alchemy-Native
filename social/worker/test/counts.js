// Every number that is kept beside what it counts, and how to count it afresh.
// The tests hold the two against each other after all kinds of use.

const live = (x) => `${x}.status = 'live'`;

export const COUNTS = {
  'plays of a song': ['tracks', 'plays_n', `SELECT (SELECT COUNT(*) FROM plays WHERE track_id = x.id) + (SELECT COALESCE(SUM(n), 0) FROM replays WHERE track_id = x.id)`],
  "plays that don't chart": ['tracks', 'boost_plays_n', `SELECT (SELECT COUNT(*) FROM plays WHERE track_id = x.id AND source IN ('boost', 'link', 'radio', 'push', 'crew', 'spotlight')) + (SELECT COALESCE(SUM(n), 0) FROM replays WHERE track_id = x.id)`],
  'likes of a song': ['tracks', 'likes_n', `SELECT COUNT(*) FROM likes WHERE track_id = x.id`],
  'comments on a song': ['tracks', 'comments_n', `SELECT COUNT(*) FROM comments c WHERE c.track_id = x.id AND ${live('c')} AND c.anonymous = 0`],
  'extra feedback': ['tracks', 'feedback_n', `SELECT COUNT(*) FROM judgments WHERE track_id = x.id AND feedback_only = 1`],
  'judges of a song': ['tracks', 'judged_count', `SELECT COUNT(*) FROM judgments WHERE track_id = x.id AND calibration = 0`],
  'comments on a battle': ['battles', 'comments_n', `SELECT COUNT(*) FROM comments c WHERE c.track_id = x.id AND ${live('c')} AND c.anonymous = 0`],
  'votes in a battle': ['battles', 'votes_n', `SELECT COUNT(*) FROM battle_votes WHERE battle_id = x.id`],
  'likes of a comment': ['comments', 'likes_n', `SELECT COUNT(*) FROM comment_likes WHERE comment_id = x.id`],
  followers: ['users', 'followers_n', `SELECT COUNT(*) FROM follows WHERE followee_id = x.id`],
  following: ['users', 'following_n', `SELECT COUNT(*) FROM follows WHERE follower_id = x.id`],
  'songs someone judged': ['users', 'judgments', `SELECT COUNT(*) FROM judgments WHERE judge_id = x.id`],
  credits: ['users', 'credits', `SELECT COALESCE(SUM(delta), 0) FROM credit_ledger WHERE user_id = x.id`],
  crowns: ['users', 'crowns', `SELECT COALESCE(SUM(delta), 0) FROM crown_ledger WHERE user_id = x.id`],
  'songs on a beat': ['beats', 'uses_n', `SELECT COUNT(*) FROM tracks t WHERE t.beat_id = x.id AND ${live('t')}`],
  'saves of a beat': ['beats', 'saves_n', `SELECT COUNT(*) FROM beat_saves WHERE beat_id = x.id`],
  'beats taken to the studio': ['beats', 'taken_n', `SELECT COUNT(*) FROM beat_takes WHERE beat_id = x.id`],
  'members of a crew': ['crews', 'members_n', `SELECT COUNT(*) FROM crew_members WHERE crew_id = x.id`],
  'members of a room': ['rooms', 'members_n', `SELECT COUNT(*) FROM room_members WHERE room_id = x.id`],
  'songs on a playlist': ['playlists', 'songs_n', `SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = x.id`],
  'likes of a chat message': ['room_messages', 'likes_n', `SELECT COUNT(*) FROM room_message_likes WHERE message_id = x.id`],
  'judges in a session': ['hearings', 'got', `SELECT MIN(x.wants, (SELECT COUNT(*) FROM judgments j JOIN assignments a ON a.id = j.assignment_id WHERE a.hearing_id = x.id AND j.feedback_only = 1 AND j.created_at < x.due_at AND j.created_at <= COALESCE(x.settled_at, 9e15)))`],
  'stored bytes': ['usage', 'bytes', `SELECT COALESCE(SUM(bytes), 0) FROM files WHERE x.who = '*' OR user_id = x.who`],
};

/** Every number that isn't what a recount says, in words. */
export function wrongCounts(db) {
  const out = [];
  for (const [name, [table, column, count]] of Object.entries(COUNTS)) {
    const id = table === 'usage' ? 'who' : 'id';
    for (const r of db.prepare(`SELECT x.${id} id, x.${column} said, (${count}) really FROM ${table} x WHERE x.${column} != (${count})`).all()) out.push(`${name}: ${r.id} says ${r.said}, it is ${r.really}`);
  }
  for (const t of db.prepare(`SELECT id, reacts FROM tracks`).all()) {
    const said = Object.entries(JSON.parse(t.reacts || '{}')).filter(([, n]) => n > 0).sort();
    const really = db.prepare(`SELECT kind, COUNT(*) n FROM reactions WHERE track_id = ? GROUP BY kind ORDER BY kind`).all(t.id).map((r) => [r.kind, r.n]);
    if (JSON.stringify(said) !== JSON.stringify(really)) out.push(`reactions: ${t.id} says ${JSON.stringify(said)}, it is ${JSON.stringify(really)}`);
  }
  return out;
}
