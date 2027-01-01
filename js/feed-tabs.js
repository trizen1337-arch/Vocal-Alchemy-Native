// Shared Feed navigation: artists get Radio as their last Feed section.
import { html } from './vendor/preact.js';
import { session, useSession } from './core.js';
import { Tabs } from './look.js';

export function FeedTabs() {
  useSession();
  const sections = ['Hot', 'Recent', 'Following', 'News'];
  return html`<${Tabs} options=${session.listener ? sections : [...sections, 'Radio']} selected=${session.tab === 'radio' ? 4 : session.feedSection} onSelect=${session.selectFeedSection}/>`;
}
