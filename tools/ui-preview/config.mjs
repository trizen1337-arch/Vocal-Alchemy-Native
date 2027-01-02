// Kept outside the public asset directory and Android main source set.
export const screens = ['pulse', 'radio', 'profile', 'cropper', 'lessons', 'library', 'studio', 'barvis', 'membership'];
export const webRoutes = { pulse:'/', radio:'/radio', profile:'/u/kaylo', cropper:'/edit-page',
  lessons:'/lessons', library:'/studio', studio:'/studio', barvis:'/', membership:'/membership' };
export const needsStudio = screen => ['library','studio','barvis'].includes(screen);
export const presets = { phone: [412, 868], tablet: [800, 1100], desktop: [1280, 800] };
export const androidTests = {
  studio: ['TracksSnapshots.song_portrait', 'TracksSnapshots.song_add_portrait'],
  library: ['ListSnapshots.projects_portrait', 'ListSnapshots.an_empty_studio_offers_three_ways_to_begin'],
  pulse: ['SocialScreens.home'],
  radio: ['SocialScreens.radio'],
  profile: ['SocialScreens.someone', 'SocialScreens.edit_page'],
  cropper: ['PreviewCropSnapshots.cropper'],
  lessons: ['SocialLessonSnapshots.goneThroughToTheNextOne'],
  barvis: ['BarvisSnapshots.barvis_in_a_song'],
  membership: ['SocialScreens.membership', 'SocialScreens.a_member'],
};
export function dimensions(value = 'phone') {
  if (Object.hasOwn(presets, value)) return presets[value];
  const m = /^(\d{3,4})x(\d{3,4})$/.exec(value);
  if (!m || m.slice(1).some(x => +x < 320 || +x > 2400)) throw Error('Size must be phone, tablet, desktop or WIDTHxHEIGHT (320–2400)');
  return m.slice(1).map(Number);
}
export function options(args) {
  const [mode, screen = 'pulse', size = 'phone', phase = 'before', ...flags] = args;
  if (!['web','android'].includes(mode) || !screens.includes(screen) || !['before','after'].includes(phase))
    throw Error('Usage: node tools/ui-preview/run.mjs web|android SCREEN [phone|tablet|desktop|WIDTHxHEIGHT] [before|after] [--live] [--member]');
  if (flags.some(x => !['--live','--member'].includes(x)) || (mode === 'android' && flags.length))
    throw Error('Only web supports --live and --member');
  const [width,height] = dimensions(size);
  return {mode,screen,width,height,phase,live:flags.includes('--live'),member:flags.includes('--member')};
}
export function allowedRequest(url, origin) {
  const u = new URL(url);
  return ['data:', 'blob:', 'about:'].includes(u.protocol) || u.origin === origin;
}
