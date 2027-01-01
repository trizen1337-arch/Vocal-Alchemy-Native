import { html, useEffect, useRef, useState } from './vendor/preact.js';
import { api, day, q, session, usePages, useSession } from './core.js';
import { act, ask, Empty, Labeled, More, Page, Panel, PicturePick, Push, Scroll, SwitchRow, TextAction, useUrl, Waiting, Words } from './look.js';

const pageOf = (path) => async (before) => {
  const result = await api.get(path + (before ? `${path.includes('?') ? '&' : '?'}before=${q(before)}` : ''));
  return [result.news, result.next];
};

function externalLink(value) {
  try {
    const url = new URL(value);
    if (url.protocol === 'https:' && !url.username && !url.password && !/[\s\\]/.test(value)) return url.href;
  } catch { /* the editor may still contain a partial URL */ }
  return null;
}

const emphasis = (line) => line.split(/(\*\*[^*\n]+\*\*|\*[^*\n]+\*)/).map((part) =>
  part.startsWith('**') && part.endsWith('**') && part.length > 4 ? html`<strong>${part.slice(2, -2)}</strong>`
    : part.startsWith('*') && part.endsWith('*') && part.length > 2 ? html`<em>${part.slice(1, -1)}</em>` : part);

function FormattedNews({ text }) {
  return text.split(/\n[ \t]*\n/).map((block) => {
    const lines = block.split('\n');
    if (lines.every((line) => /^-\s+\S/.test(line))) {
      return html`<ul>${lines.map((line) => html`<li>${emphasis(line.replace(/^-\s+/, ''))}</li>`)}</ul>`;
    }
    return html`<p style="white-space:pre-wrap;overflow-wrap:anywhere">${lines.map(emphasis).map((line, i) => i ? [html`<br/>`, line] : line)}</p>`;
  });
}

function Story({ item, children, preview = false }) {
  const link = externalLink(item.link);
  return html`<${Panel}>
    ${item.picture && html`<img class="newspic" src=${item.picture} alt="" loading="lazy"/>`}
    ${item.author?.id === 'system_barvis' && html`<a href="/u/BARVIS">Official · @BARVIS</a>`}
    <h2 style="overflow-wrap:anywhere">${item.title}</h2>
    ${item.formattedBody != null
      ? (item.formattedBody && html`<${FormattedNews} text=${item.formattedBody}/>`)
      : (item.body && html`<${Words} text=${item.body} className="dim"/>`)}
    ${link && html`<p><a class="accent" href=${link} target="_blank" rel="noopener noreferrer">Open announcement link</a></p>`}
    ${item.target && !preview && html`<${TextAction} text="Take a look" onClick=${() => session.follow_(item.target)}/>`}
    ${item.at && html`<p class="tiny">${day(item.at)}${item.pinned ? ' · Pinned' : ''}${item.status === 'archived' ? ' · Archived' : ''}</p>`}
    ${children}
  <//>`;
}

export function NewNewsPage() {
  useSession();
  const owner = !!session.me?.owner;
  return html`<${Page} title="New announcement" close>
    <${Scroll} className="form">
      ${owner ? html`<${NewsEditor} done=${() => session.back()}/>` : html`<${Empty} title="Owner access required" body="Sign in as the Deivox owner to manage announcements."/>`}
    <//><//>`;
}

function NewsEditor({ item, done, saved }) {
  const [f, set] = useState(() => ({
    title: item?.title ?? '', text: item?.formattedBody ?? item?.body ?? '', link: item?.link ?? '',
    target: item?.target ?? '', pinned: !!item?.pinned, releaseCode: '',
  }));
  const [preview, setPreview] = useState(false), [picture, setPicture] = useState(null);
  const previewPicture = useUrl(picture);
  const [writing, setWriting] = useState(false);
  const busy = useRef(false), previewHeading = useRef(null);
  useEffect(() => { if (preview) previewHeading.current?.focus(); }, [preview]);
  const field = (key) => (value) => set((old) => ({ ...old, [key]: value }));
  const badLink = f.link.trim() && !externalLink(f.link.trim());
  const ready = f.title.trim().length >= 2 && !badLink && (!f.releaseCode || (+f.releaseCode > 0 && +f.releaseCode <= 2_000_000_000));
  const save = async () => {
    if (busy.current || !ready) return;
    busy.current = true;
    setWriting(true);
    try {
      await act(async () => {
        const data = { title: f.title.trim(), link: f.link.trim(), target: f.target.trim() };
        if (!item || item.formattedBody != null || f.text.trim() !== item.body) data.formattedBody = f.text.trim();
        if (item?.status !== 'archived') data.pinned = f.pinned;
        let id = item?.id;
        if (id) await api.patch(`/v1/admin/news/${q(id)}`, data);
        else ({ id } = await api.post('/v1/admin/news', { ...data, asBarvis: f.asBarvis === true, releaseCode: f.releaseCode ? +f.releaseCode : undefined }));
        let pictureMissing = false;
        if (picture) {
          try { await api.picture(`/v1/admin/news/${q(id)}/picture`, picture); }
          catch { pictureMissing = true; }
        }
        for (const key of ['news-public', 'news-owner-live', 'news-owner-archived', 'pinned']) session.kept.delete(key);
        saved?.();
        done();
        session.say(pictureMissing ? 'Announcement saved. To retry the picture, open Edit.' : item ? 'Announcement saved' : 'Announcement published');
      });
    } finally {
      busy.current = false;
      setWriting(false);
    }
  };
  return preview ? html`<div class="col">
    <h2 tabIndex="-1" ref=${previewHeading}>Announcement preview</h2>
    <${Story} preview item=${{ ...f, formattedBody: f.text, picture: previewPicture || item?.picture }}/>
    <div class="col"><${Push} text=${item ? 'Save changes' : 'Publish announcement'} onClick=${save} disabled=${writing}/><${Push} text="Back to editing" look="quiet" onClick=${() => setPreview(false)} disabled=${writing}/><${Push} text="Cancel" look="quiet" onClick=${done} disabled=${writing}/></div>
  </div>` : html`<${Panel}>
    <h2>${item ? 'Edit announcement' : 'New announcement'}</h2>
    <${Labeled} label="Title" value=${f.title} onInput=${field('title')} max=${80} capitals autofocus/>
    <${Labeled} label="Text" value=${f.text} onInput=${field('text')} max=${2000} lines=${6} hint="Use **bold**, *italic* and lines starting with - for bullets."/>
    <${Labeled} label="Optional link" value=${f.link} onInput=${field('link')} max=${300} mode="url" placeholder="https://" error=${badLink ? 'Enter a valid HTTPS address.' : undefined}/>
    <details><summary>More options</summary>
      ${!f.asBarvis && !item?.author && html`<${PicturePick} frame="banner" picked=${picture} now=${item?.picture} onPick=${setPicture}/>`}
      <${Labeled} label="Leads to" value=${f.target} onInput=${field('target')} max=${80} placeholder="beatday or contest:c_…" hint="Leave it empty if it's only to read"/>
      ${!item && html`<${Labeled} label="Published version code" value=${f.releaseCode} onInput=${(x) => field('releaseCode')(x.replace(/\D/g, ''))} max=${10} mode="numeric" hint="Optional. Connects this announcement to an existing update and prevents duplicates."/>`}
    </details>
    ${!item && !picture && session.me?.canPostAsBarvis && html`<${SwitchRow} bare text="Post as @BARVIS" about="Official tips, tutorials and announcements" on=${!!f.asBarvis} onChange=${field('asBarvis')}/>`}
    ${item?.status !== 'archived'  && html`<${SwitchRow} bare text="Keep it at the top of the feed" about="Until people close it" on=${f.pinned} onChange=${field('pinned')}/>`}
    <div class="col"><${Push} text="Preview announcement" disabled=${!ready} onClick=${() => setPreview(true)}/><${TextAction} text="Cancel" onClick=${done}/></div>
  <//>`;
}

export function NewsList() {
  useSession();
  const owner = !!session.me?.owner;
  const [archive, setArchive] = useState(false), [editor, setEditor] = useState(null);
  const pages = usePages(owner ? (archive ? 'news-owner-archived' : 'news-owner-live') : 'news-public',
    pageOf(owner ? '/v1/admin/news' + (archive ? '?archived=1' : '') : '/v1/news'));
  const refresh = () => { session.kept.delete('pinned'); return pages.again(); };
  const change = (item, patch, message) => act(async () => {
    const path = `/v1/admin/news/${q(item.id)}`;
    if (patch) await api.patch(path, patch);
    else await api.delete(path);
    // Archive and restore move an item between the lists.
    session.kept.delete(archive ? 'news-owner-live' : 'news-owner-archived');
    session.say(message);
    await refresh();
  });
  return html`<${Scroll} again=${pages.again} busy=${pages.busy} className="gaps">
    ${owner && html`<${Panel}><div class="col">
      <${Push} text="New announcement" icon="Plus" onClick=${() => { setArchive(false); setEditor({}); }}/>
      <${TextAction} text=${archive ? 'Show published' : 'Show archived'} onClick=${() => { setEditor(null); setArchive(!archive); }}/>
    </div><//>`}
    ${owner && editor && html`<${NewsEditor} key=${editor.id || 'new'} item=${editor.id ? editor : null} done=${() => setEditor(null)} saved=${refresh}/>`}
    ${pages.items == null
      ? (pages.failed ? html`<${Empty} title="Couldn’t load News" body=${pages.failed} action="Try again" onAction=${pages.again}/>` : html`<${Waiting}/>`)
      : pages.items.length ? pages.items.map((item) => html`<${Story} key=${item.id} item=${item}>
        ${owner && html`<div class="line" style="flex-wrap:wrap">
          <${TextAction} text="Edit" onClick=${() => setEditor(item)}/>
          ${!archive && html`<${TextAction} text=${item.pinned ? 'Unpin' : 'Pin'} onClick=${() => change(item, { pinned: !item.pinned }, item.pinned ? 'Unpinned' : 'Pinned')}/>`}
          <${TextAction} text=${archive ? 'Restore' : 'Archive'} onClick=${() => change(item, { status: archive ? 'live' : 'archived' }, archive ? 'Announcement restored' : 'Announcement archived')}/>
          <${TextAction} text="Delete" onClick=${() => ask('Delete announcement?', 'This removes the announcement and its picture. This cannot be undone.', 'Delete', () => change(item, null, 'Announcement deleted'))}/>
        </div>`}
      <//>`) : html`<${Empty} g="News" title=${archive ? 'No archived announcements' : 'No news yet'} body="Contests, winners and what's new in Deivox will be here."/>`}
    <${More} pages=${pages}/>
  <//>`;
}

export function NewsPage() {
  return html`<${Page} title="News"><${NewsList}/><//>`;
}
