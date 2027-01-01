import { localizedDate, localizedNumber, onLanguageChange, setText, t } from './localization.js';
import { api } from './api.js';
const dateLabel = localizedDate({
  timeZone: 'Asia/Seoul', year: 'numeric', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', hourCycle: 'h23'
});
const numbers = localizedNumber();

function countLabel(count) {
  return count === null ? '–' : numbers.format(count);
}

function createByline(post) {
  const date = document.createElement(post.publishedAt ? 'time' : 'span');
  if (post.publishedAt) date.dateTime = new Date(post.publishedAt).toISOString();
  date.textContent = post.publishedAt ? dateLabel.format(post.publishedAt) : t('작성 시각 미등록');
  return [date];
}

function applyPost(post, data) {
  post.likes = data.likeCount;
  post.liked = data.likedByMe;
  if (data.viewCount !== undefined) post.views = data.viewCount;
  if (data.readByMe !== undefined) post.read = data.readByMe;
  if (data.body !== undefined) post.message = data.body;
}

export function attachAnnouncementBoard({ onOpen }) {
  const get = id => document.getElementById(id);
  const anchor = get('bulletin-anchor');
  const toggle = get('bulletin-toggle');
  const flyout = get('bulletin-flyout');
  const list = get('bulletin-list');
  const article = get('bulletin-post');
  const status = get('bulletin-status');
  const retry = get('bulletin-retry');
  const back = get('bulletin-back');
  const byline = get('bulletin-byline');
  const views = get('bulletin-views');
  const like = get('bulletin-like');
  const likes = get('bulletin-likes');
  const feedback = get('bulletin-feedback');
  const scroll = list.parentElement;
  const entries = new Map();
  const pendingLikes = new Map();
  let pending;
  let detailRequest;
  let returnTo;
  let activePost;
  let listTop = 0;
  const isOpen = () => !flyout.inert;

  function paintCounts(entry) {
    const post = entry.post;
    const viewText = t('조회 {count}', { count: countLabel(post.views ?? null) });
    entry.title.style.fontWeight = post.read === false ? 'bold' : '';
    const likeCount = countLabel(post.likes);
    entry.stats.textContent = viewText + ' · ' + t('좋아요 {count}', { count: likeCount });
    if (activePost !== post) return;
    views.textContent = viewText;
    likes.textContent = likeCount;
    like.setAttribute('aria-pressed', String(post.liked === true));
    like.disabled = post.liked === null || pendingLikes.has(post.id) || Boolean(detailRequest);
  }

  like.addEventListener('click', async () => {
    const post = activePost;
    if (!post || post.liked === null || pendingLikes.has(post.id)) return;
    feedback.hidden = true;
    const request = api(`/notices/${post.id}/like`, { method: post.liked ? 'DELETE' : 'PUT' });
    pendingLikes.set(post.id, request);
    paintCounts(entries.get(post.id));
    try {
      const data = await request;
      const current = entries.get(post.id);
      if (current) applyPost(current.post, data);
    } catch (error) {
      // A timed-out response can still have changed the server's liked state.
      const latest = await api(`/notices/${post.id}`).catch(() => null);
      if (latest && entries.has(post.id)) applyPost(entries.get(post.id).post, latest);
      if (isOpen() && activePost === post) {
        setText(feedback, error.message || '좋아요를 저장하지 못했어요. 다시 눌러 주세요.');
        feedback.hidden = false;
      }
    } finally {
      pendingLikes.delete(post.id);
      const entry = entries.get(post.id);
      if (entry) paintCounts(entry);
    }
  });

  async function showPost(post, trigger) {
    detailRequest?.abort();
    const request = new AbortController();
    detailRequest = request;
    activePost = post;
    returnTo = trigger;
    listTop = scroll.scrollTop;
    get('bulletin-title').textContent = post.title;
    get('bulletin-message').textContent = post.message ?? t('공지를 불러오고 있어요.');
    byline.replaceChildren(...createByline(post));
    feedback.hidden = true;
    list.hidden = true;
    article.hidden = false;
    paintCounts(entries.get(post.id));
    scroll.scrollTop = 0;
    back.focus({ preventScroll: true });
    try {
      if (pendingLikes.has(post.id)) await pendingLikes.get(post.id).catch(() => {});
      const data = await api(`/notices/${post.id}`, { signal: request.signal });
      if (detailRequest !== request) return;
      applyPost(post, data);
      get('bulletin-message').textContent = post.message;
      const read = await api(`/notices/${post.id}/read`, { method: 'PUT', signal: request.signal }).catch(() => null);
      if (detailRequest === request && read) {
        post.views = read.viewCount;
        post.read = read.readByMe;
      }
    } catch {
      if (detailRequest === request) setText(get('bulletin-message'), '공지를 불러오지 못했어요.');
    } finally {
      if (detailRequest === request) {
        detailRequest = null;
        paintCounts(entries.get(post.id));
      }
    }
  }

  function showList(focus = false) {
    detailRequest?.abort();
    detailRequest = null;
    activePost = null;
    article.hidden = true;
    list.hidden = false;
    if (focus && returnTo?.isConnected) {
      scroll.scrollTop = listTop;
      returnTo.focus({ preventScroll: true });
    }
  }

  async function load() {
    pending?.abort();
    const request = new AbortController();
    pending = request;
    showList();
    entries.clear();
    list.replaceChildren();
    retry.hidden = true;
    status.hidden = false;
    setText(status, '공지를 불러오고 있어요.');
    try {
      if (pendingLikes.size) await Promise.allSettled(pendingLikes.values());
      if (pending !== request || !isOpen()) return;
      const posts = [];
      let page = 0;
      let result;
      do {
        result = await api('/notices', { query: { page, size: 100 }, signal: request.signal });
        for (const item of result.notices) {
          const post = { id: item.noticeId, title: item.title, publishedAt: Date.parse(item.firstPublishedAt) };
          applyPost(post, item);
          posts.push(post);
        }
        page++;
      } while (page < result.totalPages);
      if (pending !== request || !isOpen()) return;
      status.hidden = posts.length > 0;
      setText(status, posts.length ? '' : '등록된 공지가 없어요.');
      list.replaceChildren(...posts.map(post => {
        const row = document.createElement('li');
        const button = document.createElement('button');
        const title = document.createElement('span');
        const date = document.createElement('span');
        const stats = document.createElement('span');
        button.type = 'button';
        title.textContent = post.title;
        date.className = 'bulletin-byline';
        date.append(...createByline(post));
        stats.className = 'bulletin-post-counts';
        button.append(title, date, stats);
        const entry = { post, date, stats, title };
        entries.set(post.id, entry);
        paintCounts(entry);
        button.addEventListener('click', () => showPost(post, button));
        row.append(button);
        return row;
      }));
    } catch {
      if (pending !== request || request.signal.aborted || !isOpen()) return;
      setText(status, '공지를 불러오지 못했어요.');
      retry.hidden = false;
    } finally {
      if (pending === request) pending = null;
    }
  }

  onLanguageChange(() => {
    for (const entry of entries.values()) {
      entry.date.replaceChildren(...createByline(entry.post));
      paintCounts(entry);
    }
    if (activePost) byline.replaceChildren(...createByline(activePost));
  });

  function open() {
    onOpen();
    flyout.inert = false;
    anchor.dataset.open = '';
    toggle.setAttribute('aria-expanded', 'true');
    load();
  }

  function close(returnFocus = false) {
    if (!isOpen()) return;
    flyout.inert = true;
    delete anchor.dataset.open;
    toggle.setAttribute('aria-expanded', 'false');
    pending?.abort();
    detailRequest?.abort();
    detailRequest = null;
    pending = null;
    activePost = null;
    if (returnFocus) toggle.focus({ preventScroll: true });
  }

  toggle.addEventListener('click', () => isOpen() ? close() : open());
  retry.addEventListener('click', load);
  back.addEventListener('click', () => showList(true));
  document.addEventListener('pointerdown', event => {
    if (!anchor.contains(event.target)) close();
  });
  return { isOpen, close };
}
