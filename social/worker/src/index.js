import { myPlayBeta, withdrawPlayBeta, reviewPlayBeta, exportPlayBeta, managePlayBeta } from './playBeta.js';
import { reviewAge } from './ageReview.js';
import { startEmail, checkEmail } from './emailJoin.js';
import { googleAvailability, startGoogle, googleCallback, finishGoogle, unlinkGoogle } from './googleIdentity.js';
import { acceptRules, requireCommunityRules, rulesPolicy, withdrawRules } from './communityRules.js';
// Deivox social backend: one Worker, D1 for data, R2 for sound and pictures.
// Bindings (wrangler.toml): DB (D1), MEDIA (R2), AI (Workers AI, for Barvis).
// Vars: OPEN_SIGNUPS, PAYMENTS_ENABLED, TAKEDOWN_CONTACT, COPYRIGHT_AGENT.
// SELLER_NAME and SITE_URL for the shop.
// Secrets: AUTH_PEPPER, OWNER_CODE while there is no account yet, and
// STRIPE_KEY and STRIPE_WEBHOOK_SECRET for the shop.

import { HttpError, json } from './util.js';
import * as auth from './auth.js';
import * as profile from './profile.js';
import * as tracks from './tracks.js';
import * as graph from './graph.js';
import * as mod from './moderation.js';
import * as judge from './judge.js';
import * as feeds from './feeds.js';
import * as top from './top.js';
import * as leagues from './leagues.js';
import * as air from './battleRadio.js';
import * as battles from './battles.js';
import * as beats from './beats.js';
import * as contests from './contests.js';
import * as crews from './crews.js';
import * as career from './career.js';
import * as members from './members.js';
import * as playlists from './playlists.js';
import * as discover from './discover.js';
import * as news from './news.js';
import { receive as releaseNews } from './releaseNews.js';
import * as notices from './notices.js';
import { groups } from './emoji.js';
import * as messages from './messages.js';
import * as rooms from './rooms.js';
import * as collab from './collab.js';
import * as cyphers from './cyphers.js';
import * as shared from './shared.js';
import * as money from './money.js';
import * as share from './share.js';
import * as stats from './stats.js';
import * as problems from './problems.js';
import * as pages from './pages.js';
import * as team from './team.js';
import * as pay from './pay.js';
import * as play from './play.js';
import { fits } from './fits.js';
import * as hearings from './hearings.js';
import * as reviews from './teamreviews.js';
import * as safety from './safety.js';
import * as quiet from './quiet.js';
import * as ages from './ages.js';
import * as young from './young.js';
import * as youngRooms from './youngRooms.js';
import * as referrals from './referrals.js';
import * as editorial from './editorial.js';
import { rewardPolicy, setRewardPolicy } from './editorialRewards.js';
import * as editorialPicks from './editorialPicks.js';
import * as gifts from './gifts.js';
import * as titling from './titling.js';
import { show } from './views.js';
import * as radio from './radio.js';
import * as listening from './music/listening.js';
import * as barvis from './barvis.js';
import { picture, privatePicture } from './media.js';
import { housekeeping } from './settle.js';

// [method, pattern, handler(request, env, url, ...params)]
// Community writes require current rules. The optional fourth argument selects an age capability, with true meaning publish.
const ROUTES = [
  ['GET', '/v1/emoji', () => json({ groups })],
  ['GET', '/v1/health', () => json({ ok: true })],
  ['GET', '/v1/legal', (r, env) => pages.legal(env)],
  ['GET', '/rules', (r, env) => pages.rules(env)],
  ['GET', '/privacy', (r, env) => pages.privacy(env)],
  ['GET', '/takedown', (r, env) => pages.takedown(env)],
  ['GET', '/terms', (r, env) => pages.terms(env)],
  ['GET', '/paid/:id', (r, env, u, id) => pay.backToApp(u, id)],
  ['GET', '/delete-account', (r, env) => pages.deleteAccount(env)],
  ['GET', '/child-safety', (r, env) => pages.childSafety(env)],
  ['POST', '/v1/webhooks/github-release', (r, env) => releaseNews(r, env)],
  ['GET', '/v1/app', (r, env) => problems.newest(env)],
  ['POST', '/v1/problems', (r, env) => problems.tellProblem(r, env)],
  ['GET', '/i/:id', (r, env, u, id) => picture(r, env, id)],
  ['GET', '/v1/pictures/:id', (r, env, u, id) => privatePicture(r, env, id)],
  ['GET', '/s/:id', (r, env, u, id) => share.sharePage(env, u, id)],
  ['GET', '/s/:id/audio', (r, env, u, id) => share.shareAudio(r, env, id)],
  ['GET', '/s/:id/art', (r, env, u, id) => share.publicArtwork(r, env, id)],
  ['HEAD', '/s/:id/audio', (r, env, u, id) => share.shareAudio(r, env, id)],
  ['GET', '/artist/:handle', (r, env, u, h) => share.artistPage(env, h)],
  ['GET', '/artist/:handle/art', (r, env, u, h) => share.publicArtwork(r, env, h, true)],
  ['PUT', '/v1/me/public-profile', (r, env) => share.publishArtist(r, env, true)],
  ['DELETE', '/v1/me/public-profile', (r, env) => share.publishArtist(r, env, false)],
  ['POST', '/s/:id/heard', (r, env, u, id) => share.shareHeard(r, env, id)],

  // Quiet pages: by their link, and for whoever has one
  ['GET', '/v1/looks/:n', (r, env, u, n) => quiet.drawn(n)],
  ['GET', '/q/:key', (r, env, u, k) => quiet.quietPage(env, k)],
  ['GET', '/q/:key/:song', (r, env, u, k, id) => quiet.quietSong(env, k, id)],
  ['GET', '/q/:key/:song/audio', (r, env, u, k, id) => quiet.quietAudio(r, env, k, id)],
  ['POST', '/q/:key/:song/heard', (r, env, u, k, id) => quiet.quietHeard(env, k, id)],
  ['GET', '/q/:key/:song/report', (r, env, u, k, id) => quiet.askReport(env, k, id)],
  ['POST', '/q/:key/:song/report', (r, env, u, k, id) => quiet.takeReport(r, env, k, id)],
  ['GET', '/v1/quiet', (r, env) => quiet.mine(r, env)],
  ['POST', '/v1/quiet/pages', (r, env) => quiet.makePage(r, env), true],
  ['GET', '/v1/quiet/pages/:id', (r, env, u, id) => quiet.getPage(r, env, id)],
  ['PATCH', '/v1/quiet/pages/:id', (r, env, u, id) => quiet.editPage(r, env, id), true],
  ['DELETE', '/v1/quiet/pages/:id', (r, env, u, id) => quiet.dropPage(r, env, id)],
  ['POST', '/v1/quiet/pages/:id/songs', (r, env, u, id) => quiet.makeSong(r, env, id), true],
  ['PUT', '/v1/quiet/songs/:id/audio', (r, env, u, id) => quiet.songAudio(r, env, id), true],
  ['GET', '/v1/quiet/songs/:id/audio', (r, env, u, id) => quiet.hear(r, env, id)],
  ['DELETE', '/v1/quiet/songs/:id', (r, env, u, id) => quiet.dropSong(r, env, id)],
  ['GET', '/v1/admin/quiet', (r, env) => quiet.people(r, env)],
  ['POST', '/v1/admin/quiet', (r, env) => quiet.invite(r, env)],

  // Ages: what the store says, a parent's yes, and what people under 18 hear and post (ages.js, young.js)
  ['GET', '/v1/me/age', (r, env) => ages.myAge(r, env)],
  ['POST', '/v1/me/age-signal', (r, env) => ages.takeSignal(r, env)],
  ['POST', '/v1/me/young/parent', (r, env) => ages.askParent(r, env)],
  ['POST', '/v1/me/young/code', () => ages.noCode()],
  ['GET', '/v1/parent', (r, env) => ages.noAccounts(r, env)],
  ['POST', '/v1/parent/look', (r, env) => ages.lookAsParent(r, env)],
  ['POST', '/v1/parent/say', (r, env) => ages.sayAsParent(r, env)],
  ['POST', '/v1/parent/back', (r, env) => ages.leaveAsParent(r, env, 'back')],
  ['POST', '/v1/parent/no', (r, env) => ages.leaveAsParent(r, env, 'no')],
  ['POST', '/v1/parent/delete', (r, env) => ages.leaveAsParent(r, env, 'delete', profile.erase)],
  ['POST', '/v1/parent/link', (r, env) => ages.newLink(r, env)],
  ['GET', '/v1/admin/young', (r, env) => ages.youngQueue(r, env)],
  ['POST', '/v1/admin/young', (r, env) => ages.sendBack(r, env)],
  ['GET', '/v1/young/rooms', (r, env) => youngRooms.rooms(r, env)],
  ['GET', '/v1/young/rooms/:id/messages', (r, env, u, id) => youngRooms.messages(r, env, id, u)],
  ['POST', '/v1/young/rooms/:id/messages', (r, env, u, id) => youngRooms.say(r, env, id)],
  ['DELETE', '/v1/young/rooms/:id/messages/:mid', (r, env, u, id, m) => youngRooms.takeBack(r, env, id, m)],
  ['PUT', '/v1/young/rooms/:id/messages/:mid/hide', (r, env, u, id, m) => youngRooms.hide(r, env, id, m)],
  ['DELETE', '/v1/young/hidden', (r, env) => youngRooms.showAll(r, env)],
  ['GET', '/v1/shelf', (r, env) => young.shelf(env)],
  ['GET', '/v1/shelf/:id/audio', (r, env, u, id) => young.shelfAudio(r, env, id)],
  ['POST', '/v1/shelf/:id/report', (r, env, u, id) => young.reportShelf(r, env, id)],
  ['PUT', '/v1/shelf/:id', (r, env, u, id) => young.onShelf(r, env, id, true)],
  ['DELETE', '/v1/shelf/:id', (r, env, u, id) => young.onShelf(r, env, id, false)],
  ['GET', '/v1/young/songs', (r, env, u) => young.songs(r, env, u)],
  ['GET', '/v1/young/mine', (r, env) => young.mine(r, env)],
  ['POST', '/v1/young/songs', (r, env) => young.makeSong(r, env)],
  ['PUT', '/v1/young/songs/:id/audio', (r, env, u, id) => young.sendAudio(r, env, id)],
  ['GET', '/v1/young/songs/:id/audio', (r, env, u, id) => young.songAudio(r, env, id)],
  ['DELETE', '/v1/young/songs/:id', (r, env, u, id) => tracks.deleteTrack(r, env, id)],
  ['PUT', '/v1/young/songs/:id/save', (r, env, u, id) => young.save(r, env, id, true)],
  ['DELETE', '/v1/young/songs/:id/save', (r, env, u, id) => young.save(r, env, id, false)],

  // Accounts
  ['POST', '/v1/admin/age-review', reviewAge],
  ['DELETE', '/v1/me/google', unlinkGoogle],
  ['GET', '/v1/me/identity', auth.myIdentity],
  ['GET', '/v1/me/editorial', editorial.mine],
  ['GET', '/v1/editorial/tracks/:id', (r, env, u, id) => editorialPicks.trackPicks(r, env, id)],
  ['GET', '/v1/admin/editorial-rewards', rewardPolicy],
  ['PUT', '/v1/admin/editorial-rewards/:kind', (r, env, u, kind) => setRewardPolicy(r, env, kind)],
  ['GET', '/v1/admin/editorial/:handle', (r, env, u, handle) => editorial.inspect(r, env, handle)],
  ['PUT', '/v1/admin/editorial/:handle', (r, env, u, handle) => editorial.setAssignment(r, env, handle)],
  ['PUT', '/v1/me/email', auth.enableEmailSignIn],
  ['DELETE', '/v1/me/email', auth.removeEmailSignIn],
  ['GET', '/v1/play-beta', myPlayBeta],
  ['POST', '/v1/play-beta/withdraw', withdrawPlayBeta],
  ['GET', '/v1/play-beta/manage', reviewPlayBeta],
  ['GET', '/v1/play-beta/export', exportPlayBeta],
  ['POST', '/v1/play-beta/manage', managePlayBeta],
  ['POST', '/v1/email/start', (r, env) => startEmail(r, env, (group) => ages.groupsOpen(env).includes(group) && ages.placeOpen(r, env, group))],
  ['POST', '/v1/email/check', checkEmail],
  ['GET', '/v1/google', googleAvailability],
  ['POST', '/v1/google/start', startGoogle],
  ['GET', '/v1/google/callback', googleCallback],
  ['POST', '/v1/google/finish', finishGoogle],
  ['GET', '/v1/community-rules', rulesPolicy],
  ['POST', '/v1/me/rules', acceptRules],
  ['DELETE', '/v1/me/rules', withdrawRules],
  ['PUT', '/v1/admin/play-reviewer/:handle', (r, env, u, h) => auth.provisionPlayReviewer(r, env, h)],
  ['GET', '/v1/enrollment', referrals.availability],
  ['GET', '/v1/admin/enrollment', referrals.ownerPolicy],
  ['PUT', '/v1/admin/enrollment', referrals.setPolicy],
  ['GET', '/v1/career/referrals', referrals.mine],
  ['POST', '/v1/career/referrals', referrals.generate, true],
  ['POST', '/v1/career/referrals/:id/claim', (r, env, u, id) => referrals.claim(r, env, id), true],
  ['POST', '/v1/signup', (r, env) => auth.signup(r, env)],
  ['POST', '/v1/login', (r, env) => auth.login(r, env)],
  ['POST', '/v1/password/claim', (r, env) => auth.claimPassword(r, env)],
  ['POST', '/v1/signout', (r, env) => auth.signout(r, env)],
  ['POST', '/v1/me/confirm', (r, env) => auth.confirm(r, env)],
  ['POST', '/v1/me/password', (r, env) => auth.changePassword(r, env)],
  ['POST', '/v1/me/recovery-code', (r, env) => auth.renewRecovery(r, env)],
  ['POST', '/v1/me/two-step', (r, env) => auth.startTwoStep(r, env)],
  ['PUT', '/v1/me/two-step', (r, env) => auth.setTwoStep(r, env, true)],
  ['DELETE', '/v1/me/two-step', (r, env) => auth.setTwoStep(r, env, false)],
  ['GET', '/v1/me/devices', (r, env) => auth.devices(r, env)],
  ['DELETE', '/v1/me/devices', (r, env) => auth.dropDevices(r, env)],
  ['DELETE', '/v1/me/devices/:id', (r, env, u, id) => auth.dropDevices(r, env, id)],
  ['POST', '/v1/invites', (r, env) => auth.createInvite(r, env)],

  // Profiles and people
  ['GET', '/v1/me', (r, env) => profile.me(r, env)],
  ['PATCH', '/v1/me', (r, env) => profile.updateMe(r, env)],
  ['DELETE', '/v1/me', (r, env) => profile.deleteMe(r, env)],
  ['PUT', '/v1/me/avatar', (r, env) => profile.myPicture(r, env, 'avatar', true), 'editPublicProfile'],
  ['DELETE', '/v1/me/avatar', (r, env) => profile.myPicture(r, env, 'avatar', false)],
  ['PUT', '/v1/me/banner', (r, env) => profile.myPicture(r, env, 'banner', true), 'editPublicProfile'],
  ['DELETE', '/v1/me/banner', (r, env) => profile.myPicture(r, env, 'banner', false)],
  ['GET', '/v1/me/stats', (r, env, u) => stats.myStats(r, env, u)],
  ['GET', '/v1/me/blocks', (r, env) => profile.myBlocks(r, env)],
  ['GET', '/v1/me/playlists', (r, env, u) => playlists.myPlaylists(r, env, u)],
  ['GET', '/v1/users', (r, env, u) => discover.searchUsers(r, env, u)],
  ['GET', '/v1/users/:handle', (r, env, u, h) => graph.getProfile(r, env, h)],
  ['GET', '/v1/users/:handle/tracks', (r, env, u, h) => tracks.userTracks(r, env, h)],
  ['GET', '/v1/users/:handle/battles', (r, env, u, h) => battles.userBattles(r, env, h)],
  ['GET', '/v1/users/:handle/playlists', (r, env, u, h) => playlists.userPlaylists(r, env, h)],
  ['GET', '/v1/users/:handle/followers', (r, env, u, h) => graph.listFollows(r, env, h, 'followers')],
  ['GET', '/v1/users/:handle/following', (r, env, u, h) => graph.listFollows(r, env, h, 'following')],
  ['PUT', '/v1/users/:handle/follow', (r, env, u, h) => graph.follow(r, env, h, true)],
  ['DELETE', '/v1/users/:handle/follow', (r, env, u, h) => graph.follow(r, env, h, false)],
  ['PUT', '/v1/users/:handle/block', (r, env, u, h) => graph.block(r, env, h, true)],
  ['DELETE', '/v1/users/:handle/block', (r, env, u, h) => graph.block(r, env, h, false)],
  ['GET', '/v1/activity', (r, env, u) => notices.activity(r, env, u)],
  ['POST', '/v1/activity/seen', (r, env) => notices.seen(r, env)],
  ['GET', '/v1/pulse', (r, env, u) => notices.pulse(r, env, u)],

  // Songs
  ['POST', '/v1/tracks', (r, env) => tracks.createTrack(r, env), true],
  ['GET', '/v1/tracks/:id', (r, env, u, id) => tracks.getTrack(r, env, id)],
  ['PATCH', '/v1/tracks/:id', (r, env, u, id) => tracks.editTrack(r, env, id), true],
  ['DELETE', '/v1/tracks/:id', (r, env, u, id) => tracks.deleteTrack(r, env, id)],
  ['PUT', '/v1/tracks/:id/audio', (r, env, u, id) => tracks.uploadPart(r, env, id, 'audio'), true],
  ['PUT', '/v1/tracks/:id/preview', (r, env, u, id) => tracks.uploadPart(r, env, id, 'preview'), true],
  ['GET', '/v1/tracks/:id/audio/piece', (r, env, u, id) => tracks.partPiece(r, env, u, id, 'audio', false)],
  ['PUT', '/v1/tracks/:id/audio/piece', (r, env, u, id) => tracks.partPiece(r, env, u, id, 'audio', true), true],
  ['GET', '/v1/tracks/:id/preview/piece', (r, env, u, id) => tracks.partPiece(r, env, u, id, 'preview', false)],
  ['PUT', '/v1/tracks/:id/preview/piece', (r, env, u, id) => tracks.partPiece(r, env, u, id, 'preview', true), true],
  ['PUT', '/v1/tracks/:id/cover', (r, env, u, id) => tracks.cover(r, env, id, true), true],
  ['DELETE', '/v1/tracks/:id/cover', (r, env, u, id) => tracks.cover(r, env, id, false)],
  ['POST', '/v1/tracks/:id/publish', (r, env, u, id) => tracks.publish(r, env, id), true],
  ['POST', '/v1/tracks/:id/finish', (r, env, u, id) => tracks.finish(r, env, id), true],
  ['POST', '/v1/tracks/:id/play', (r, env, u, id) => tracks.play(r, env, id)],
  ['PUT', '/v1/tracks/:id/like', (r, env, u, id) => tracks.like(r, env, id, true)],
  ['DELETE', '/v1/tracks/:id/like', (r, env, u, id) => tracks.like(r, env, id, false)],
  ['GET', '/v1/tracks/:id/likes', (r, env, u, id) => tracks.likers(r, env, id)],
  ['PUT', '/v1/tracks/:id/react/:kind', (r, env, u, id, k) => tracks.react(r, env, id, k, true)],
  ['DELETE', '/v1/tracks/:id/react/:kind', (r, env, u, id, k) => tracks.react(r, env, id, k, false)],
  ['GET', '/v1/tracks/:id/stats', (r, env, u, id) => tracks.stats(r, env, id)],
  ['GET', '/v1/tags', (r, env) => tracks.myAsks(r, env)],
  ['POST', '/v1/tracks/:id/feat', (r, env, u, id) => tracks.acceptFeat(r, env, id), true],
  ['DELETE', '/v1/tracks/:id/feat', (r, env, u, id) => tracks.leaveFeat(r, env, id)],
  ['PUT', '/v1/tracks/:id/share', (r, env, u, id) => share.setShared(r, env, id, true), true],
  ['DELETE', '/v1/tracks/:id/share', (r, env, u, id) => share.setShared(r, env, id, false)],
  ['GET', '/v1/tracks/:id/comments', (r, env, u, id) => tracks.listComments(r, env, id)],
  ['POST', '/v1/tracks/:id/comments', (r, env, u, id) => tracks.postComment(r, env, id), 'comment'],
  ['DELETE', '/v1/comments/:id', (r, env, u, id) => tracks.deleteComment(r, env, id)],
  ['PUT', '/v1/comments/:id/like', (r, env, u, id) => tracks.likeComment(r, env, id, true)],
  ['DELETE', '/v1/comments/:id/like', (r, env, u, id) => tracks.likeComment(r, env, id, false)],
  ['PUT', '/v1/comments/:id/pin', (r, env, u, id) => tracks.pinComment(r, env, id, true)],
  ['DELETE', '/v1/comments/:id/pin', (r, env, u, id) => tracks.pinComment(r, env, id, false)],
  ['POST', '/v1/comments/:id/mark', (r, env, u, id) => judge.markFeedback(r, env, id)],
  ['GET', '/v1/media/:id/audio', (r, env, u, id) => tracks.media(r, env, id, 'audio')],
  ['GET', '/v1/media/:id/preview', (r, env, u, id) => tracks.media(r, env, id, 'preview')],

  // Judging
  ['POST', '/v1/judge/next', (r, env) => judge.next(r, env)],
  ['GET', '/v1/judge/stats', (r, env) => judge.stats(r, env)],
  ['PUT', '/v1/judge/for', (r, env) => judge.judgeFor(r, env)],
  ['GET', '/v1/judge/feedback', (r, env, u) => judge.feedback(r, env, u)],
  ['GET', '/v1/judge/:id/audio', (r, env, u, id) => judge.audio(r, env, id)],
  ['POST', '/v1/judge/:id/ping', (r, env, u, id) => judge.ping(r, env, id)],
  ['POST', '/v1/judge/:id/skip', (r, env, u, id) => judge.skip(r, env, id)],
  ['POST', '/v1/judge/:id/rate', (r, env, u, id) => judge.rate(r, env, id), true],
  ['POST', '/v1/tracks/:id/listens', (r, env, u, id) => judge.buyListens(r, env, id)],

  // Feeds, charts, Discover
  ['GET', '/v1/feed/new', (r, env, u) => feeds.feedNew(r, env, u)],
  ['GET', '/v1/feed/following', (r, env, u) => feeds.feedFollowing(r, env, u)],
  ['GET', '/v1/feed/hot', (r, env, u) => feeds.feedHot(r, env, u)],
  ['GET', '/v1/feed/featured', (r, env, u) => feeds.feedFeatured(r, env, u)],
  ['GET', '/v1/feed/tag/:tag', (r, env, u, t) => feeds.feedTag(r, env, t, u)],
  ['POST', '/v1/tracks/:id/push', (r, env, u, id) => feeds.push(r, env, id), true],
  ['GET', '/v1/push', (r, env, u) => feeds.pushStatus(r, env, u)],
  ['GET', '/v1/charts', (r, env, u) => top.charts(r, env, u)],
  ['GET', '/v1/top/:kind', (r, env, u, k) => top.top(r, env, k, u)],
  ['GET', '/v1/discover', (r, env) => discover.discover(r, env)],
  ['GET', '/v1/search', (r, env, u) => discover.search(r, env, u)],
  ['GET', '/v1/suggest', (r, env, u) => discover.suggest(r, env, u)],
  ['GET', '/v1/fits', (r, env, u) => fits(r, env, u)],
  ['GET', '/v1/news', (r, env, u) => news.list(r, env, u)],
  ['GET', '/v1/career', (r, env) => career.career(r, env)],
  ['POST', '/v1/career/checkin', (r, env) => career.checkin(r, env)],
  ['POST', '/v1/career/claim', (r, env) => career.claim(r, env)],
  ['GET', '/v1/membership', (r, env) => members.membership(r, env)],
  ['POST', '/v1/membership', (r, env) => members.spendOnIt(r, env)],
  ['GET', '/v1/tracks/:id/session', (r, env, u, id) => hearings.hearing(r, env, id)],
  ['POST', '/v1/tracks/:id/session', (r, env, u, id) => hearings.askHearing(r, env, id), true],
  ['GET', '/v1/tracks/:id/hits', (r, env, u, id) => tracks.getHits(r, env, id)],
  ['PUT', '/v1/tracks/:id/hits', (r, env, u, id) => tracks.putHits(r, env, id), true],
  ['GET', '/v1/tracks/:id/review', (r, env, u, id) => reviews.reviews(r, env, id)],
  ['POST', '/v1/tracks/:id/review', (r, env, u, id) => reviews.ask(r, env, id), true],
  ['DELETE', '/v1/tracks/:id/review', (r, env, u, id) => reviews.callOff(r, env, id)],
  ['GET', '/v1/gift/:handle', (r, env, u, h) => gifts.gift(r, env, h)],
  ['POST', '/v1/gift/:handle', (r, env, u, h) => gifts.give(r, env, h)],
  ['GET', '/v1/radio', (r, env) => radio.radio(r, env)],
  ['GET', '/v1/radio/picks', (r, env) => radio.picks(r, env)],
  ['GET', '/v1/radio/stations', (r, env) => listening.stations(r, env)],
  ['GET', '/v1/radio/station', (r, env, u) => listening.station(r, env, u)],
  ['PUT', '/v1/radio/:id', (r, env, u, id) => radio.pick(r, env, id, true)],
  ['DELETE', '/v1/radio/:id', (r, env, u, id) => radio.pick(r, env, id, false)],

  // Listening, and what a song is (music/)
  ['GET', '/v1/listen', (r, env) => listening.home(r, env)],
  ['GET', '/v1/listen/history', (r, env, u) => listening.history(r, env, u)],
  ['DELETE', '/v1/listen/history', (r, env) => listening.clearHistory(r, env)],
  ['GET', '/v1/listen/liked', (r, env, u) => listening.liked(r, env, u)],
  ['GET', '/v1/listen/settings', (r, env) => listening.settings(r, env)],
  ['PUT', '/v1/listen/settings', (r, env) => listening.setSettings(r, env)],
  ['DELETE', '/v1/listen/taste', (r, env) => listening.resetTaste(r, env)],
  ['GET', '/v1/explore', (r, env, u) => listening.explore(r, env, u)],
  ['GET', '/v1/music/words', () => listening.words()],
  ['GET', '/v1/tracks/:id/related', (r, env, u, id) => listening.related(r, env, id)],
  ['GET', '/v1/tracks/:id/music', (r, env, u, id) => listening.music(r, env, id)],
  ['PUT', '/v1/tracks/:id/music', (r, env, u, id) => listening.setMusic(r, env, id), true],
  ['PUT', '/v1/tracks/:id/music/says', (r, env, u, id) => listening.saySo(r, env, id), 'comment'],
  ['GET', '/v1/tracks/:id/music/history', (r, env, u, id) => listening.musicHistory(r, env, id)],
  ['GET', '/v1/users/:handle/music', (r, env, u, h) => listening.artistMusic(r, env, h)],
  ['GET', '/v1/beats/match', (r, env, u) => listening.beatMatch(r, env, u)],
  ['GET', '/v1/beats/:id/music', (r, env, u, id) => listening.music(r, env, id)],
  ['PUT', '/v1/beats/:id/music', (r, env, u, id) => listening.setMusic(r, env, id), true],

  // Barvis listens: automatic feedback, for the artist and who is on the song
  ['GET', '/v1/barvis', (r, env) => barvis.mine(r, env)],
  ['GET', '/v1/kinds', (r, env) => barvis.kinds(r, env)],
  ['GET', '/v1/tracks/:id/barvis', (r, env, u, id) => barvis.onSong(r, env, id)],
  ['POST', '/v1/tracks/:id/barvis', (r, env, u, id) => barvis.send(r, env, id), true],
  ['PUT', '/v1/tracks/:id/barvis', (r, env, u, id) => barvis.say(r, env, id), true],
  ['GET', '/v1/admin/styles', (r, env) => barvis.styles(r, env)],
  ['GET', '/v1/admin/styles/:key', (r, env, u, key) => barvis.style(r, env, key, false)],
  ['PATCH', '/v1/admin/styles/:key', (r, env, u, key) => barvis.style(r, env, key, true)],

  // The shop on the website
  ['GET', '/v1/shop', (r, env) => pay.shop(r, env)],
  ['POST', '/v1/shop/checkout', (r, env) => pay.checkout(r, env)],
  ['POST', '/v1/play/orders', (r, env) => play.order(r, env)],
  ['POST', '/v1/play/purchases', (r, env) => play.bought(r, env)],
  ['GET', '/v1/shop/orders/:id', (r, env, u, id) => pay.order(r, env, id)],
  ['PUT', '/v1/shop/renewal', (r, env) => pay.renewal(r, env, true)],
  ['DELETE', '/v1/shop/renewal', (r, env) => pay.renewal(r, env, false)],
  ['POST', '/v1/shop/card', (r, env) => pay.card(r, env)],
  ['POST', '/v1/stripe', (r, env) => pay.hook(r, env)],

  // Battles
  ['GET', '/v1/leagues', (r, env) => leagues.board(r, env)],
  ['POST', '/v1/leagues/:mode', (r, env, u, mode) => leagues.signup(r, env, mode)],
  ['POST', '/v1/matches/:id/verse', (r, env, u, id) => leagues.submit(r, env, id), true],
  ['PUT', '/v1/spotlights/:id', (r, env, u, id) => leagues.spotlight(r, env, id)],
  ['GET', '/v1/battle-radio', (r, env) => air.radio(r, env)],
  ['GET', '/v1/battles/:id/promote', (r, env, u, id) => air.quote(r, env, id)],
  ['POST', '/v1/battles/:id/promote', (r, env, u, id) => air.promote(r, env, id)],
  ['POST', '/v1/pitches/:id', (r, env, u, id) => air.pitch(r, env, id), true],
  ['GET', '/v1/pitches', (r, env) => air.inbox(r, env)],
  ['DELETE', '/v1/pitches/:id', (r, env, u, id) => air.inbox(r, env, id)],
  ['POST', '/v1/battles', (r, env) => battles.createBattle(r, env), true],
  ['GET', '/v1/battles', (r, env, u) => battles.listBattles(r, env, u)],
  ['GET', '/v1/battles/:id', (r, env, u, id) => battles.getBattle(r, env, id)],
  ['DELETE', '/v1/battles/:id', (r, env, u, id) => battles.endBattle(r, env, id, false)],
  ['POST', '/v1/battles/:id/answer', (r, env, u, id) => battles.answerBattle(r, env, id), true],
  ['POST', '/v1/battles/:id/decline', (r, env, u, id) => battles.endBattle(r, env, id, true)],
  ['POST', '/v1/battles/:id/heard', (r, env, u, id) => battles.heard(r, env, id)],
  ['POST', '/v1/battles/:id/vote', (r, env, u, id) => battles.vote(r, env, id)],
  ['GET', '/v1/battles/:id/comments', (r, env, u, id) => battles.battleComments(r, env, id)],
  ['POST', '/v1/battles/:id/comments', (r, env, u, id) => battles.commentOnBattle(r, env, id), 'comment'],

  // Beats
  ['POST', '/v1/beats', (r, env) => beats.createBeat(r, env), true],
  ['GET', '/v1/beats', (r, env, u) => beats.listBeats(r, env, u)],
  ['GET', '/v1/beatday', (r, env) => beats.getBeatDay(r, env)],
  ['GET', '/v1/beats/:id', (r, env, u, id) => beats.getBeat(r, env, id)],
  ['PATCH', '/v1/beats/:id', (r, env, u, id) => beats.editBeat(r, env, id), true],
  ['DELETE', '/v1/beats/:id', (r, env, u, id) => beats.deleteBeat(r, env, id)],
  ['PUT', '/v1/beats/:id/audio', (r, env, u, id) => beats.uploadBeatAudio(r, env, id), true],
  ['GET', '/v1/beats/:id/audio/piece', (r, env, u, id) => beats.beatPiece(r, env, u, id, false)],
  ['PUT', '/v1/beats/:id/audio/piece', (r, env, u, id) => beats.beatPiece(r, env, u, id, true), true],
  ['GET', '/v1/beats/:id/audio', (r, env, u, id) => beats.beatAudio(r, env, id)],
  ['PUT', '/v1/beats/:id/cover', (r, env, u, id) => beats.beatCover(r, env, id, true), true],
  ['DELETE', '/v1/beats/:id/cover', (r, env, u, id) => beats.beatCover(r, env, id, false)],
  ['POST', '/v1/beats/:id/publish', (r, env, u, id) => beats.publishBeat(r, env, id), true],
  ['PUT', '/v1/beats/:id/save', (r, env, u, id) => beats.saveBeat(r, env, id, true)],
  ['DELETE', '/v1/beats/:id/save', (r, env, u, id) => beats.saveBeat(r, env, id, false)],
  ['POST', '/v1/beats/:id/take', (r, env, u, id) => beats.takeBeat(r, env, id)],

  // Playlists
  ['POST', '/v1/playlists', (r, env) => playlists.createPlaylist(r, env), true],
  ['GET', '/v1/playlists', (r, env, u) => playlists.listPlaylists(r, env, u)],
  ['GET', '/v1/playlists/:id', (r, env, u, id) => playlists.getPlaylist(r, env, id)],
  ['PATCH', '/v1/playlists/:id', (r, env, u, id) => playlists.editPlaylist(r, env, id), true],
  ['DELETE', '/v1/playlists/:id', (r, env, u, id) => playlists.deletePlaylist(r, env, id)],
  ['PUT', '/v1/playlists/:id/cover', (r, env, u, id) => playlists.playlistCover(r, env, id, true), true],
  ['DELETE', '/v1/playlists/:id/cover', (r, env, u, id) => playlists.playlistCover(r, env, id, false)],
  ['PUT', '/v1/playlists/:id/tracks/:track', (r, env, u, id, t) => playlists.playlistTrack(r, env, id, t, true), true],
  ['DELETE', '/v1/playlists/:id/tracks/:track', (r, env, u, id, t) => playlists.playlistTrack(r, env, id, t, false)],
  ['POST', '/v1/playlists/:id/order', (r, env, u, id) => playlists.orderPlaylist(r, env, id), true],

  // Crews
  ['POST', '/v1/crews', (r, env) => crews.createCrew(r, env), true],
  ['GET', '/v1/crews', (r, env) => crews.myCrews(r, env)],
  ['GET', '/v1/crew-list', (r, env, u) => crews.listCrews(r, env, u)],
  ['POST', '/v1/crews/join', (r, env) => crews.joinCrew(r, env)],
  ['GET', '/v1/crews/:slug', (r, env, u, s) => crews.getCrew(r, env, s)],
  ['PATCH', '/v1/crews/:slug', (r, env, u, s) => crews.editCrew(r, env, s), true],
  ['DELETE', '/v1/crews/:slug', (r, env, u, s) => crews.closeCrew(r, env, s)],
  ['PUT', '/v1/crews/:slug/picture', (r, env, u, s) => crews.crewPicture(r, env, s, 'picture', true), true],
  ['DELETE', '/v1/crews/:slug/picture', (r, env, u, s) => crews.crewPicture(r, env, s, 'picture', false)],
  ['PUT', '/v1/crews/:slug/banner', (r, env, u, s) => crews.crewPicture(r, env, s, 'banner', true), 'editPublicProfile'],
  ['DELETE', '/v1/crews/:slug/banner', (r, env, u, s) => crews.crewPicture(r, env, s, 'banner', false)],
  ['POST', '/v1/crews/:slug/request', (r, env, u, s) => crews.requestCrew(r, env, s), true],
  ['DELETE', '/v1/crews/:slug/request', (r, env, u, s) => crews.dropRequest(r, env, s)],
  ['GET', '/v1/crews/:slug/requests', (r, env, u, s) => crews.listRequests(r, env, s)],
  ['POST', '/v1/crews/:slug/requests/:handle', (r, env, u, s, h) => crews.answerRequest(r, env, s, h)],
  ['POST', '/v1/crews/:slug/leave', (r, env, u, s) => crews.leaveCrew(r, env, s)],
  ['POST', '/v1/crews/:slug/members/:handle', (r, env, u, s, h) => crews.editMember(r, env, s, h)],
  ['DELETE', '/v1/crews/:slug/members/:handle', (r, env, u, s, h) => crews.removeMember(r, env, s, h)],
  ['POST', '/v1/crews/:slug/invites', (r, env, u, s) => crews.crewSignupInvite(r, env, s)],
  ['POST', '/v1/crews/:slug/push', (r, env, u, s) => crews.crewPush(r, env, s), true],
  ['GET', '/v1/crews/:slug/room', (r, env, u, s) => rooms.crewRoom(r, env, s)],

  // Contests
  ['GET', '/v1/contests', (r, env, u) => contests.listContests(r, env, u)],
  ['GET', '/v1/contests/:id', (r, env, u, id) => contests.getContest(r, env, id)],
  ['GET', '/v1/contests/:id/beat', (r, env, u, id) => contests.contestBeat(r, env, id)],
  ['POST', '/v1/contests/:id/enter', (r, env, u, id) => contests.enterContest(r, env, id), true],

  // Making a song together
  ['POST', '/v1/cyphers', (r, env) => cyphers.createCypher(r, env), true],
  ['GET', '/v1/cyphers', (r, env, u) => cyphers.listCyphers(r, env, u)],
  ['GET', '/v1/cyphers/:id', (r, env, u, id) => cyphers.getCypher(r, env, id)],
  ['DELETE', '/v1/cyphers/:id', (r, env, u, id) => cyphers.endCypher(r, env, id)],
  ['POST', '/v1/cyphers/:id/join', (r, env, u, id) => cyphers.joinCypher(r, env, id), true],
  ['POST', '/v1/cyphers/:id/leave', (r, env, u, id) => cyphers.leaveCypher(r, env, id)],
  ['POST', '/v1/cyphers/:id/invite', (r, env, u, id) => cyphers.inviteTo(r, env, id)],
  ['PUT', '/v1/cyphers/:id/order', (r, env, u, id) => cyphers.orderCypher(r, env, id), true],
  ['POST', '/v1/cyphers/:id/person', (r, env, u, id) => cyphers.onPerson(r, env, id)],
  ['GET', '/v1/cyphers/:id/beat', (r, env, u, id) => cyphers.cypherBeat(r, env, id)],
  ['GET', '/v1/cyphers/:id/verses/:handle', (r, env, u, id, h) => cyphers.getVerse(r, env, id, h)],
  ...['beat', 'verse'].flatMap((part) => [
    ['PUT', `/v1/cyphers/:id/${part}`, (r, env, u, id) => cyphers.sendTo(r, env, u, id, part, false), true],
    ['PUT', `/v1/cyphers/:id/${part}/piece`, (r, env, u, id) => cyphers.sendTo(r, env, u, id, part, true), true],
    ['GET', `/v1/cyphers/:id/${part}/piece`, (r, env, u, id) => cyphers.sendTo(r, env, u, id, part, true, false)],
  ]),
  // Songs made together. /v1/collabs below is the two-person way before it, for apps up to alpha 26.
  ['POST', '/v1/shared', (r, env) => shared.createShared(r, env), true],
  ['GET', '/v1/shared', (r, env, u) => shared.listShared(r, env, u)],
  ['GET', '/v1/shared/:id', (r, env, u, id) => shared.getShared(r, env, id)],
  ['PATCH', '/v1/shared/:id', (r, env, u, id) => shared.changeShared(r, env, id), true],
  ['DELETE', '/v1/shared/:id', (r, env, u, id) => shared.endShared(r, env, id)],
  ['POST', '/v1/shared/:id/join', (r, env, u, id) => shared.joinShared(r, env, id)],
  ['POST', '/v1/shared/:id/leave', (r, env, u, id) => shared.leaveShared(r, env, id)],
  ['POST', '/v1/shared/:id/invite', (r, env, u, id) => shared.inviteShared(r, env, id)],
  ['POST', '/v1/shared/:id/person', (r, env, u, id) => shared.onSharedPerson(r, env, id)],
  ['POST', '/v1/shared/:id/studio', (r, env, u, id) => shared.enterStudio(r, env, id)],
  ['GET', '/v1/shared/:id/studio', (r, env, u, id) => shared.lookAtStudio(r, env, id)],
  ['POST', '/v1/shared/:id/studio/beat', (r, env, u, id) => shared.stillInStudio(r, env, id), true],
  ['POST', '/v1/shared/:id/studio/leave', (r, env, u, id) => shared.leaveStudio(r, env, id)],
  ['POST', '/v1/shared/:id/studio/ask', (r, env, u, id) => shared.askForStudio(r, env, id)],
  ['GET', '/v1/shared/:id/project', (r, env, u, id) => shared.sharedProject(r, env, u, id)],
  ['POST', '/v1/shared/:id/versions', (r, env, u, id) => shared.saveShared(r, env, id), true],
  ['POST', '/v1/shared/:id/back', (r, env, u, id) => shared.backShared(r, env, id), true],
  ['PUT', '/v1/shared/:id/words', (r, env, u, id) => shared.writeWords(r, env, id), true],
  ['DELETE', '/v1/shared/:id/words/:word', (r, env, u, id, w) => shared.dropWords(r, env, id, w)],
  ['GET', '/v1/shared/:id/mix', (r, env, u, id) => shared.sharedMix(r, env, id)],
  ['PUT', '/v1/shared/:id/mix', (r, env, u, id) => shared.sendMix(r, env, u, id, false), true],
  ['PUT', '/v1/shared/:id/mix/piece', (r, env, u, id) => shared.sendMix(r, env, u, id, true), true],
  ['GET', '/v1/shared/:id/mix/piece', (r, env, u, id) => shared.sendMix(r, env, u, id, true, false)],
  ['GET', '/v1/shared/:id/files/:name', (r, env, u, id, n) => shared.sharedFile(r, env, id, n)],
  ['PUT', '/v1/shared/:id/files/:name', (r, env, u, id, n) => shared.sendShared(r, env, u, id, n, false), true],
  ['PUT', '/v1/shared/:id/files/:name/piece', (r, env, u, id, n) => shared.sendShared(r, env, u, id, n, true), true],
  ['GET', '/v1/shared/:id/files/:name/piece', (r, env, u, id, n) => shared.sendShared(r, env, u, id, n, true, false)],
  ['POST', '/v1/collabs', (r, env) => collab.createCollab(r, env), true],
  ['GET', '/v1/collabs', (r, env) => collab.listCollabs(r, env)],
  ['GET', '/v1/collabs/:id', (r, env, u, id) => collab.getCollab(r, env, id)],
  ['POST', '/v1/collabs/:id/answer', (r, env, u, id) => collab.answerCollab(r, env, id)],
  ['PUT', '/v1/collabs/:id/files', (r, env, u, id) => collab.addFile(r, env, id, u), true],
  ['GET', '/v1/collabs/:id/files/:file', (r, env, u, id, f) => collab.getFile(r, env, id, f)],
  ['DELETE', '/v1/collabs/:id/files/:file', (r, env, u, id, f) => collab.removeFile(r, env, id, f)],
  ['POST', '/v1/collabs/:id/pass', (r, env, u, id) => collab.passTurn(r, env, id)],
  ['POST', '/v1/collabs/:id/done', (r, env, u, id) => collab.finishCollab(r, env, id), true],

  // Chat
  ['GET', '/v1/chats', (r, env, u) => messages.chats(r, env, u)],
  ['GET', '/v1/messages', (r, env) => messages.inbox(r, env)],
  ['GET', '/v1/messages/:handle', (r, env, u, h) => messages.thread(r, env, h, u)],
  ['POST', '/v1/messages/:handle', (r, env, u, h) => messages.send(r, env, h), 'contact'],
  ['POST', '/v1/messages/:handle/answer', (r, env, u, h) => messages.answerRequest(r, env, h)],
  ['PUT', '/v1/messages/:handle/mute', (r, env, u, h) => messages.muteThread(r, env, h, true)],
  ['DELETE', '/v1/messages/:handle/mute', (r, env, u, h) => messages.muteThread(r, env, h, false)],
  ['PUT', '/v1/dm/:id/like', (r, env, u, id) => messages.likeMessage(r, env, id, true)],
  ['PUT', '/v1/dm/:id/reaction', (r, env, u, id) => messages.likeMessage(r, env, id, true, u.searchParams.get('emoji')), 'contact'],
  ['DELETE', '/v1/dm/:id/like', (r, env, u, id) => messages.likeMessage(r, env, id, false)],
  ['DELETE', '/v1/dm/:id/reaction', (r, env, u, id) => messages.likeMessage(r, env, id, false, u.searchParams.get('emoji'))],
  ['DELETE', '/v1/dm/:id', (r, env, u, id) => messages.removeMessage(r, env, id)],
  ['GET', '/v1/rooms', (r, env, u) => rooms.listRooms(r, env, u)],
  ['POST', '/v1/rooms', (r, env) => rooms.createRoom(r, env), true],
  ['GET', '/v1/rooms/:id', (r, env, u, id) => rooms.getRoom(r, env, id)],
  ['PATCH', '/v1/rooms/:id', (r, env, u, id) => rooms.editRoom(r, env, id), true],
  ['PUT', '/v1/rooms/:id/picture', (r, env, u, id) => rooms.roomPicture(r, env, id, true), true],
  ['DELETE', '/v1/rooms/:id/picture', (r, env, u, id) => rooms.roomPicture(r, env, id, false)],
  ['PUT', '/v1/rooms/:id/mute', (r, env, u, id) => rooms.muteRoom(r, env, id, true)],
  ['DELETE', '/v1/rooms/:id/mute', (r, env, u, id) => rooms.muteRoom(r, env, id, false)],
  ['POST', '/v1/rooms/:id/join', (r, env, u, id) => rooms.joinRoom(r, env, id)],
  ['POST', '/v1/rooms/:id/leave', (r, env, u, id) => rooms.leaveRoom(r, env, id)],
  ['POST', '/v1/rooms/:id/members', (r, env, u, id) => rooms.addMember(r, env, id)],
  ['DELETE', '/v1/rooms/:id/members/:handle', (r, env, u, id, h) => rooms.removeMember(r, env, id, h)],
  ['POST', '/v1/rooms/:id/mods', (r, env, u, id) => rooms.setMod(r, env, id)],
  ['GET', '/v1/rooms/:id/messages', (r, env, u, id) => rooms.roomMessages(r, env, id, u)],
  ['POST', '/v1/rooms/:id/messages', (r, env, u, id) => rooms.sendRoomMessage(r, env, id), 'contact'],
  ['PUT', '/v1/rooms/:id/messages/:mid/like', (r, env, u, id, m) => rooms.likeRoomMessage(r, env, id, m, true)],
  ['PUT', '/v1/rooms/:id/messages/:mid/reaction', (r, env, u, id, m) => rooms.likeRoomMessage(r, env, id, m, true, u.searchParams.get('emoji')), 'contact'],
  ['DELETE', '/v1/rooms/:id/messages/:mid/like', (r, env, u, id, m) => rooms.likeRoomMessage(r, env, id, m, false)],
  ['DELETE', '/v1/rooms/:id/messages/:mid/reaction', (r, env, u, id, m) => rooms.likeRoomMessage(r, env, id, m, false, u.searchParams.get('emoji'))],
  ['DELETE', '/v1/rooms/:id/messages/:mid', (r, env, u, id, m) => rooms.removeRoomMessage(r, env, id, m)],

  // What a paid reviewer of the first days wrote
  ['GET', '/v1/tracks/:id/reviews', (r, env, u, id) => money.myReviews(r, env, id)],

  // Reports, and the team's tools
  ['POST', '/v1/reports', (r, env) => mod.report(r, env)],
  ['GET', '/v1/features', (r, env) => safety.features(env, { quiet: quiet.quietOn(env), blindBattles: true, ages: ages.agesFeature(env, r) })],
  ['GET', '/v1/safety/holds', (r, env) => safety.list(r, env)],
  ['GET', '/v1/safety/holds/:id', (r, env, u, id) => safety.open(r, env, id)],
  ['POST', '/v1/safety/holds/:id', (r, env, u, id) => safety.decide(r, env, id)],
  ['GET', '/v1/safety/holds/:id/items/:kind', (r, env, u, id, kind) => safety.item(r, env, id, kind)],
  ['GET', '/v1/admin/reports', (r, env) => team.queue(r, env)],
  ['POST', '/v1/admin/actions', (r, env) => team.act(r, env)],
  ['GET', '/v1/admin/stats', (r, env) => team.stats(r, env)],
  ['GET', '/v1/admin/log', (r, env, u) => team.log(r, env, u)],
  ['GET', '/v1/admin/team', (r, env, u) => team.people(r, env, u)],
  ['GET', '/v1/team/reviews', (r, env) => reviews.queue(r, env)],
  ['GET', '/v1/team/reviews/:id', (r, env, u, id) => reviews.open(r, env, id)],
  ['POST', '/v1/team/reviews/:id', (r, env, u, id) => reviews.deliver(r, env, id), true],
  ['DELETE', '/v1/team/reviews/:id', (r, env, u, id) => reviews.giveBack(r, env, id)],
  ['POST', '/v1/team/reviews/:id/take', (r, env, u, id) => reviews.take(r, env, id)],
  ['POST', '/v1/team/reviews/:id/ping', (r, env, u, id) => reviews.ping(r, env, id)],
  ['PUT', '/v1/team/reviews/:id/helped', (r, env, u, id) => reviews.helped(r, env, id)],
  ['DELETE', '/v1/team/shortlist/:id', (r, env, u, id) => reviews.pass(r, env, id)],
  ['GET', '/v1/team/:type/:id', (r, env, u, type, id) => team.card(r, env, type, id)],
  ['GET', '/v1/team/:type/:id/picture/:which', (r, env, u, type, id, which) => team.pictureOf(r, env, type, id, which)],
  ['POST', '/v1/admin/credits', (r, env) => team.giveCredits(r, env)],
  ['GET', '/v1/admin/problems', (r, env, u) => problems.listProblems(r, env, u)],
  ['PUT', '/v1/admin/problems/:id/done', (r, env, u, id) => problems.closeProblem(r, env, id, true)],
  ['DELETE', '/v1/admin/problems/:id/done', (r, env, u, id) => problems.closeProblem(r, env, id, false)],
  ['POST', '/v1/admin/releases', (r, env) => problems.announce(r, env)],
  ['DELETE', '/v1/admin/releases/:code', (r, env, u, code) => problems.takeBack(r, env, code)],
  ['POST', '/v1/admin/roles', (r, env) => team.setRole(r, env)],
  ['POST', '/v1/admin/membership', (r, env) => members.giveMembership(r, env)],
  ['POST', '/v1/admin/spotlight', (r, env) => editorialPicks.spotlight(r, env)],
  ['POST', '/v1/admin/feature', (r, env) => editorialPicks.feature(r, env)],
  ['POST', '/v1/admin/verify', (r, env) => team.verify(r, env)],
  ['GET', '/v1/me/titles', (r, env) => titling.mine(r, env)],
  ['PUT', '/v1/me/titles', (r, env) => titling.wear(r, env)],
  ['GET', '/v1/me/titles/new', (r, env) => titling.fresh(r, env)],
  ['POST', '/v1/me/titles/seen', (r, env) => titling.seen(r, env)],
  ['GET', '/v1/admin/titles', (r, env) => titling.giveable(r, env)],
  ['POST', '/v1/admin/titles', (r, env) => titling.award(r, env)],
  ['DELETE', '/v1/admin/titles', (r, env) => titling.takeBack(r, env)],
  ['POST', '/v1/admin/password-reset', (r, env) => auth.adminReset(r, env)],
  ['POST', '/v1/admin/calibration', (r, env) => judge.setCalibration(r, env)],
  ['POST', '/v1/admin/beatday', (r, env) => beats.setBeatDay(r, env)],
  ['POST', '/v1/admin/contests', (r, env) => contests.createContest(r, env), true],
  ['PATCH', '/v1/admin/contests/:id', (r, env, u, id) => contests.editContest(r, env, id), true],
  ['DELETE', '/v1/admin/contests/:id', (r, env, u, id) => contests.deleteContest(r, env, id)],
  ['PUT', '/v1/admin/contests/:id/beat', (r, env, u, id) => contests.uploadBeat(r, env, id), true],
  ['PUT', '/v1/admin/contests/:id/banner', (r, env, u, id) => contests.contestBanner(r, env, id), 'editPublicProfile'],
  ['GET', '/v1/admin/news', (r, env, u) => news.manage(r, env, u)],
  ['PATCH', '/v1/admin/news/:id', (r, env, u, id) => news.edit(r, env, id), true],
  ['POST', '/v1/admin/news', (r, env) => news.create(r, env), true],
  ['GET', '/v1/admin/news/:id/picture', (r, env, u, id) => news.previewPicture(r, env, id)],
  ['PUT', '/v1/admin/news/:id/picture', (r, env, u, id) => news.picture(r, env, id), true],
  ['DELETE', '/v1/admin/news/:id', (r, env, u, id) => news.remove(r, env, id)],
].map(([method, pattern, handler, communityWrite = false]) => ({ method, communityWrite, re: new RegExp(`^${pattern.replace(/:[a-z]+/g, '([^/]+)')}$`), handler }));

export async function handle(request, env) {
  const url = new URL(request.url);
  // Some clients can't say PATCH; they POST and say it in a header.
  const method = request.method === 'POST' && request.headers.get('x-http-method-override') === 'PATCH' ? 'PATCH' : request.method;
  show.titles = titling.titlesOn(env);
  let pathMatched = false;
  for (const route of ROUTES) {
    const m = route.re.exec(url.pathname);
    if (!m) continue;
    pathMatched = true;
    if (route.method !== method) continue;
    try {
      await ages.gate(request, env, method, url.pathname);
      if (route.communityWrite) await requireCommunityRules(request, env, route.communityWrite === true ? 'publish' : route.communityWrite);
      return await route.handler(request, env, url, ...m.slice(1).map(decodeURIComponent));
    } catch (e) {
      // Without words of its own a refusal is only its code, and the apps have their words for that.
      if (e instanceof HttpError) return json({ error: e.code, message: e.message === e.code ? undefined : e.message }, e.status);
      console.error(e);
      return json({ error: 'server_error' }, 500);
    }
  }
  return json({ error: pathMatched ? 'method_not_allowed' : 'not_found' }, pathMatched ? 405 : 404);
}

/** Once a minute (wrangler.toml): what was bought through Google Play, then the next song for Barvis, and a second one while there is time. */
export async function scheduled(event, env) {
  if (event?.scheduledTime && new Date(event.scheduledTime).getUTCDay() === 1 && new Date(event.scheduledTime).getUTCHours() === 0) {
    await leagues.draw(env).catch(e => console.error('league draw',e.message));
  }
  // What /privacy says is gone after a day or a month goes then, also when nobody is around to set it off.
  if (event?.scheduledTime && new Date(event.scheduledTime).getUTCMinutes() % 10 === 0) {
    await housekeeping(env).catch((e) => console.error(JSON.stringify({ at: 'housekeeping', error: String(e?.message || e) })));
  }
  await play.lookAfter(env).catch((e) => console.error(JSON.stringify({ at: 'play', error: String(e?.message || e) })));
  for (let i = 0; i < 2; i++) if (!(await barvis.work(env))) break;
}

export default {
  fetch: (request, env) => handle(request, env),
  scheduled,
};
