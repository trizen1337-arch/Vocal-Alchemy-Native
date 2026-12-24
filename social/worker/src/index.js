// Deivox social backend: one Worker, D1 for data, R2 for audio.
// Bindings (wrangler.toml): DB (D1), MEDIA (R2).
// Vars: OPEN_SIGNUPS, PAYMENTS_ENABLED, TAKEDOWN_CONTACT, COPYRIGHT_AGENT.

import { HttpError, json } from './util.js';
import * as auth from './auth.js';
import * as tracks from './tracks.js';
import * as graph from './graph.js';
import * as mod from './moderation.js';
import * as judge from './judge.js';
import * as feeds from './feeds.js';
import * as crews from './crews.js';
import * as collab from './collab.js';
import * as money from './money.js';
import * as rooms from './rooms.js';

// [method, pattern, handler(request, env, url, ...params)]
const ROUTES = [
  ['GET', '/v1/health', (r, env) => json({ ok: true })],
  ['GET', '/v1/legal', (r, env) => mod.legal(env)],
  ['GET', '/takedown', (r, env) => mod.takedownPage(env)],

  // Stage 1
  ['POST', '/v1/signup', (r, env) => auth.signup(r, env)],
  ['POST', '/v1/signin', (r, env) => auth.signin(r, env)],
  ['POST', '/v1/login', (r, env) => auth.login(r, env)],
  ['POST', '/v1/me/password', (r, env) => auth.changePassword(r, env)],
  ['POST', '/v1/admin/password-reset', (r, env) => auth.adminReset(r, env)],
  ['POST', '/v1/password/claim', (r, env) => auth.claimPassword(r, env)],
  ['POST', '/v1/signout', (r, env) => auth.signout(r, env)],
  ['GET', '/v1/me', (r, env) => auth.me(r, env)],
  ['PATCH', '/v1/me', (r, env) => auth.updateMe(r, env)],
  ['POST', '/v1/invites', (r, env) => auth.createInvite(r, env)],
  ['GET', '/v1/users', (r, env, u) => graph.searchUsers(r, env, u)],
  ['GET', '/v1/users/:handle', (r, env, u, h) => graph.getProfile(r, env, h)],
  ['GET', '/v1/users/:handle/tracks', (r, env, u, h) => tracks.userTracks(r, env, h)],
  ['GET', '/v1/users/:handle/followers', (r, env, u, h) => graph.listFollows(r, env, h, 'followers')],
  ['GET', '/v1/users/:handle/following', (r, env, u, h) => graph.listFollows(r, env, h, 'following')],
  ['PUT', '/v1/users/:handle/follow', (r, env, u, h) => graph.follow(r, env, h, true)],
  ['DELETE', '/v1/users/:handle/follow', (r, env, u, h) => graph.follow(r, env, h, false)],
  ['POST', '/v1/tracks', (r, env) => tracks.createTrack(r, env)],
  ['GET', '/v1/tracks/:id', (r, env, u, id) => tracks.getTrack(r, env, id)],
  ['DELETE', '/v1/tracks/:id', (r, env, u, id) => tracks.deleteTrack(r, env, id)],
  ['PUT', '/v1/tracks/:id/audio', (r, env, u, id) => tracks.uploadPart(r, env, id, 'audio')],
  ['PUT', '/v1/tracks/:id/preview', (r, env, u, id) => tracks.uploadPart(r, env, id, 'preview')],
  ['POST', '/v1/tracks/:id/publish', (r, env, u, id) => tracks.publish(r, env, id)],
  ['POST', '/v1/tracks/:id/play', (r, env, u, id) => tracks.play(r, env, id)],
  ['PUT', '/v1/tracks/:id/like', (r, env, u, id) => tracks.like(r, env, id, true)],
  ['DELETE', '/v1/tracks/:id/like', (r, env, u, id) => tracks.like(r, env, id, false)],
  ['GET', '/v1/tracks/:id/comments', (r, env, u, id) => tracks.listComments(r, env, id)],
  ['POST', '/v1/tracks/:id/comments', (r, env, u, id) => tracks.postComment(r, env, id)],
  ['DELETE', '/v1/comments/:id', (r, env, u, id) => tracks.deleteComment(r, env, id)],
  ['GET', '/v1/media/:id/audio', (r, env, u, id) => tracks.media(r, env, id, 'audio')],
  ['GET', '/v1/media/:id/preview', (r, env, u, id) => tracks.media(r, env, id, 'preview')],

  // Stage 2
  ['PUT', '/v1/users/:handle/block', (r, env, u, h) => graph.block(r, env, h, true)],
  ['DELETE', '/v1/users/:handle/block', (r, env, u, h) => graph.block(r, env, h, false)],
  ['POST', '/v1/reports', (r, env) => mod.report(r, env)],
  ['GET', '/v1/admin/reports', (r, env) => mod.queue(r, env)],
  ['POST', '/v1/admin/actions', (r, env) => mod.act(r, env)],

  // Stage 3
  ['POST', '/v1/judge/next', (r, env) => judge.next(r, env)],
  ['GET', '/v1/judge/stats', (r, env) => judge.stats(r, env)],
  ['GET', '/v1/judge/:id/audio', (r, env, u, id) => judge.audio(r, env, id)],
  ['POST', '/v1/judge/:id/ping', (r, env, u, id) => judge.ping(r, env, id)],
  ['POST', '/v1/judge/:id/skip', (r, env, u, id) => judge.skip(r, env, id)],
  ['POST', '/v1/judge/:id/rate', (r, env, u, id) => judge.rate(r, env, id)],
  ['POST', '/v1/tracks/:id/listens', (r, env, u, id) => judge.buyListens(r, env, id)],
  ['POST', '/v1/admin/calibration', (r, env) => judge.setCalibration(r, env)],

  // Stage 4
  ['GET', '/v1/feed/new', (r, env, u) => feeds.feedNew(r, env, u)],
  ['GET', '/v1/feed/following', (r, env, u) => feeds.feedFollowing(r, env, u)],
  ['GET', '/v1/feed/hot', (r, env) => feeds.feedHot(r, env)],
  ['POST', '/v1/tracks/:id/push', (r, env, u, id) => feeds.push(r, env, id)],
  ['GET', '/v1/push', (r, env) => feeds.pushStatus(r, env)],
  ['GET', '/v1/charts', (r, env, u) => feeds.charts(r, env, u)],

  // Stage 5
  ['POST', '/v1/crews', (r, env) => crews.createCrew(r, env)],
  ['GET', '/v1/crews', (r, env) => crews.myCrews(r, env)],
  ['POST', '/v1/crews/join', (r, env) => crews.joinCrew(r, env)],
  ['GET', '/v1/crews/:slug', (r, env, u, s) => crews.getCrew(r, env, s)],
  ['POST', '/v1/crews/:slug/leave', (r, env, u, s) => crews.leaveCrew(r, env, s)],
  ['DELETE', '/v1/crews/:slug/members/:handle', (r, env, u, s, h) => crews.removeMember(r, env, s, h)],
  ['POST', '/v1/crews/:slug/invites', (r, env, u, s) => crews.crewSignupInvite(r, env, s)],
  ['POST', '/v1/crews/:slug/push', (r, env, u, s) => crews.crewPush(r, env, s)],
  ['GET', '/v1/contests', (r, env) => crews.listContests(r, env)],
  ['GET', '/v1/contests/:id', (r, env, u, id) => crews.getContest(r, env, id)],
  ['GET', '/v1/contests/:id/beat', (r, env, u, id) => crews.contestBeat(r, env, id)],
  ['POST', '/v1/contests/:id/enter', (r, env, u, id) => crews.enterContest(r, env, id)],
  ['POST', '/v1/admin/contests', (r, env) => crews.createContest(r, env)],
  ['PUT', '/v1/admin/contests/:id/beat', (r, env, u, id) => crews.uploadBeat(r, env, id)],

  // Stage 6
  ['POST', '/v1/collabs', (r, env) => collab.createCollab(r, env)],
  ['GET', '/v1/collabs', (r, env) => collab.listCollabs(r, env)],
  ['GET', '/v1/collabs/:id', (r, env, u, id) => collab.getCollab(r, env, id)],
  ['PUT', '/v1/collabs/:id/files', (r, env, u, id) => collab.addFile(r, env, id, u)],
  ['GET', '/v1/collabs/:id/files/:file', (r, env, u, id, f) => collab.getFile(r, env, id, f)],
  ['POST', '/v1/collabs/:id/pass', (r, env, u, id) => collab.passTurn(r, env, id)],
  ['POST', '/v1/collabs/:id/done', (r, env, u, id) => collab.finishCollab(r, env, id)],
  ['GET', '/v1/messages', (r, env) => collab.inbox(r, env)],
  ['GET', '/v1/messages/:handle', (r, env, u, h) => collab.thread(r, env, h)],
  ['POST', '/v1/messages/:handle', (r, env, u, h) => collab.send(r, env, h)],

  // Chat rooms
  ['GET', '/v1/chats', (r, env) => rooms.chats(r, env)],
  ['GET', '/v1/rooms', (r, env, u) => rooms.listRooms(r, env, u)],
  ['POST', '/v1/rooms', (r, env) => rooms.createRoom(r, env)],
  ['GET', '/v1/rooms/:id', (r, env, u, id) => rooms.getRoom(r, env, id)],
  ['POST', '/v1/rooms/:id/join', (r, env, u, id) => rooms.joinRoom(r, env, id)],
  ['POST', '/v1/rooms/:id/leave', (r, env, u, id) => rooms.leaveRoom(r, env, id)],
  ['POST', '/v1/rooms/:id/members', (r, env, u, id) => rooms.addMember(r, env, id)],
  ['DELETE', '/v1/rooms/:id/members/:handle', (r, env, u, id, h) => rooms.removeMember(r, env, id, h)],
  ['POST', '/v1/rooms/:id/mods', (r, env, u, id) => rooms.setMod(r, env, id)],
  ['GET', '/v1/rooms/:id/messages', (r, env, u, id) => rooms.roomMessages(r, env, id, u)],
  ['POST', '/v1/rooms/:id/messages', (r, env, u, id) => rooms.sendRoomMessage(r, env, id)],
  ['DELETE', '/v1/rooms/:id/messages/:mid', (r, env, u, id, m) => rooms.removeRoomMessage(r, env, id, m)],
  ['GET', '/v1/crews/:slug/room', (r, env, u, s) => rooms.crewRoom(r, env, s)],

  // Stage 7
  ['GET', '/v1/store', (r, env) => money.store(r, env)],
  ['POST', '/v1/purchases', (r, env) => money.purchase(r, env)],
  ['GET', '/v1/reviews/queue', (r, env) => money.reviewQueue(r, env)],
  ['POST', '/v1/reviews/:id', (r, env, u, id) => money.deliverReview(r, env, id)],
  ['GET', '/v1/tracks/:id/reviews', (r, env, u, id) => money.myReviews(r, env, id)],
  ['POST', '/v1/admin/roles', (r, env) => money.setRole(r, env)],
].map(([method, pattern, handler]) => {
  const names = [];
  const re = new RegExp('^' + pattern.replace(/:[a-z]+/g, (m) => { names.push(m); return '([^/]+)'; }) + '$');
  return { method, re, handler };
});

export async function handle(request, env) {
  const url = new URL(request.url);
  let pathMatched = false;
  for (const route of ROUTES) {
    const m = route.re.exec(url.pathname);
    if (!m) continue;
    pathMatched = true;
    if (route.method !== request.method) continue;
    try {
      return await route.handler(request, env, url, ...m.slice(1).map(decodeURIComponent));
    } catch (e) {
      if (e instanceof HttpError) return json({ error: e.code, message: e.message }, e.status);
      console.error(e);
      return json({ error: 'server_error' }, 500);
    }
  }
  return json({ error: pathMatched ? 'method_not_allowed' : 'not_found' }, pathMatched ? 405 : 404);
}

export default {
  fetch: (request, env) => handle(request, env),
};
