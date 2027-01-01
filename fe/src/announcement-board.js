import { localizedDate, localizedNumber, onLanguageChange, setAttribute, setText, t } from './localization.js';
import { api } from './api.js';
import { createSpeechTyper } from './speech-text.js';
import MarkdownIt from './vendor/markdown-it.min.js';

const markdown = new MarkdownIt({ html: false, breaks: true, linkify: true });
const readStorage = 'kkagong:anonymous-notice-reads';
const refreshMs = 15_000;
const alertMs = 5_000;
const alertMessage = '새로운 공지가 도착했어요.';
const publicationTopic = '/topic/notices';
const dateLabel = localizedDate({
  timeZone: 'Asia/Seoul', year: 'numeric', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit', hourCycle: 'h23'
});
const numbers = localizedNumber();

function countLabel(count) {
  return count == null ? '–' : numbers.format(count);
}

function createByline(post) {
  const date = document.createElement(post.publishedAt ? 'time' : 'span');
  if (post.publishedAt) date.dateTime = new Date(post.publishedAt).toISOString();
  date.textContent = post.publishedAt ? dateLabel.format(post.publishedAt) : t('작성 시각 미등록');
  return [date];
}

function applyLikes(post, data) {
  post.likes = data.likeCount;
  post.liked = data.likedByMe;
}

function applyReadStatus(post, data) {
  if (data.viewCount != null) post.views = Math.max(post.views ?? 0, data.viewCount);
  if (post.read !== true && data.readByMe !== undefined) post.read = data.readByMe;
}

function readAnonymousNotices() {
  try {
    const ids = JSON.parse(localStorage.getItem(readStorage));
    return new Set(Array.isArray(ids) ? ids : []);
  } catch {
    return new Set();
  }
}

export function attachAnnouncementBoard({ onOpen, onEntryClose, onPublication, stomp, viewer }) {
  const get = id => document.getElementById(id);
  const anchor = get('bulletin-anchor');
  const toggle = get('bulletin-toggle');
  const badge = get('bulletin-badge');
  const flyout = get('bulletin-flyout');
  const list = get('bulletin-list');
  const article = get('bulletin-post');
  const dialog = get('bulletin-dialog');
  const alert = get('bulletin-new');
  const bubble = alert.firstElementChild;
  const live = get('bulletin-live');
  const typer = createSpeechTyper(get('bulletin-new-text'), get('bulletin-new-remainder'));
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const status = get('bulletin-status');
  const retry = get('bulletin-retry');
  const back = get('bulletin-back');
  const expand = get('bulletin-expand');
  const title = get('bulletin-title');
  const message = get('bulletin-message');
  const byline = get('bulletin-byline');
  const views = get('bulletin-views');
  const like = get('bulletin-like');
  const likes = get('bulletin-likes');
  const feedback = get('bulletin-feedback');
  const scroll = list.parentElement;
  let entries = new Map();
  const pendingLikes = new Map();
  const publications = new Map();
  let listViewer = viewer();
  let anonymousReads = readAnonymousNotices();
  let hasLoaded = false;
  let entryPending = false;
  let entered = false;
  let subscribed = false;
  let alertPending = false;
  let likeRevision = 0;
  let pending;
  let detailRequest;
  let alertTimer;
  let alertAnimation;
  let returnTo;
  let activePost;
  let listTop = 0;
  const isOpen = () => !flyout.inert;
  const isUnread = post => listViewer === null ? !anonymousReads.has(post.id) : post.read === false;

  function paintBadge() {
    let count = 0;
    for (const { post } of entries.values()) if (isUnread(post)) count++;
    badge.hidden = count === 0;
    badge.textContent = count > 9 ? '9+' : numbers.format(count);
    setAttribute(toggle, 'aria-label', count ? '공지 게시판, 읽지 않은 공지 {count}개' : '공지 게시판', { count });
  }

  function hideAlert() {
    clearTimeout(alertTimer);
    alertAnimation?.cancel();
    typer.cancel();
    alert.hidden = true;
    live.textContent = '';
  }

  function showPendingAlert() {
    if (!alertPending || document.hidden || document.querySelector('dialog:modal')) return;
    alertPending = false;
    hideAlert();
    alert.hidden = false;
    if (!reducedMotion.matches) {
      alertAnimation = bubble.animate([
        { opacity: 0, transform: 'translateX(7px) scale(.96)', easing: 'ease-out' },
        { opacity: 1, transform: 'none', offset: .04 },
        { opacity: 1, transform: 'none', offset: .96, easing: 'ease-in' },
        { opacity: 0, transform: 'translateX(5px) scale(.98)' }
      ], { duration: alertMs, fill: 'both' });
    }
    typer.show(t(alertMessage));
    setText(live, alertMessage);
    alertTimer = setTimeout(hideAlert, alertMs);
  }

  function queueAlert() {
    alertPending = true;
    showPendingAlert();
    onPublication();
  }

  function rememberPublication(id, publishedAt) {
    const at = Date.parse(publishedAt);
    if (!Number.isFinite(at) || at <= (publications.get(id) ?? -Infinity)) return false;
    publications.set(id, at);
    return true;
  }

  async function receivePublication(event) {
    if (!Number.isSafeInteger(event?.noticeId) || event.noticeId < 1) return;
    if (!rememberPublication(event.noticeId, event.publishedAt)) return;
    queueAlert();
    // An in-flight list request may have started before the publication committed.
    await pending?.promise;
    refresh();
  }

  function paintCounts(post, entry = entries.get(post.id)) {
    const viewText = t('조회 {count}', { count: countLabel(post.views) });
    const likeCount = countLabel(post.likes);
    if (entry?.post === post) {
      const unread = isUnread(post);
      entry.row.toggleAttribute('data-unread', unread);
      entry.unread.hidden = !unread;
      const tooltip = unread ? `${post.title} (${t('읽지 않음')})` : post.title;
      if (entry.button.dataset.tooltip !== tooltip) entry.button.dataset.tooltip = tooltip;
      entry.stats.textContent = viewText + ' · ' + t('좋아요 {count}', { count: likeCount });
    }
    if (activePost !== post) return;
    views.textContent = viewText;
    likes.textContent = likeCount;
    like.setAttribute('aria-pressed', String(post.liked === true));
    like.disabled = post.liked == null || pendingLikes.has(post.id) || Boolean(detailRequest);
  }

  like.addEventListener('click', async () => {
    const post = activePost;
    if (!post || post.liked == null || pendingLikes.has(post.id)) return;
    const currentViewer = listViewer;
    feedback.hidden = true;
    const request = api(`/notices/${post.id}/like`, { method: post.liked ? 'DELETE' : 'PUT' });
    pendingLikes.set(post.id, request);
    paintCounts(post);
    try {
      const data = await request;
      if (viewer() === currentViewer) applyLikes(post, data);
    } catch (error) {
      // A timed-out response can still have changed the server's liked state.
      const latest = await api(`/notices/${post.id}`).catch(() => null);
      if (latest && viewer() === currentViewer) applyLikes(post, latest);
      if (activePost === post) {
        setText(feedback, error.message || '좋아요를 저장하지 못했어요. 다시 눌러 주세요.');
        feedback.hidden = false;
      }
    } finally {
      pendingLikes.delete(post.id);
      post.likeRevision = ++likeRevision;
      paintCounts(post);
    }
  });

  async function markRead(post, currentViewer) {
    if (currentViewer === null) {
      for (const id of readAnonymousNotices()) anonymousReads.add(id);
      anonymousReads.add(post.id);
      try { localStorage.setItem(readStorage, JSON.stringify([...anonymousReads])); } catch {}
      if (listViewer === null) paintCounts(post);
      paintBadge();
    }
    try {
      const data = await api(`/notices/${post.id}/read`, { method: 'PUT' });
      if (viewer() !== currentViewer) return;
      const entry = entries.get(post.id);
      if (entry) {
        applyReadStatus(entry.post, data);
        paintCounts(entry.post);
      }
      paintBadge();
    } catch {
      // A signed-in guest can retry the read request by opening the post again.
    }
  }

  function openDialog() {
    if (!activePost || dialog.open) return;
    hideAlert();
    flyout.hidden = true;
    collapseFlyout();
    dialog.append(article);
    dialog.showModal();
    dialog.scrollTop = 0;
  }

  async function showPost(post, trigger) {
    detailRequest?.abort();
    const request = new AbortController();
    detailRequest = request;
    const currentViewer = listViewer;
    activePost = post;
    returnTo = trigger;
    listTop = scroll.scrollTop;
    title.textContent = post.title;
    setText(message, '공지를 불러오고 있어요.');
    byline.replaceChildren(...createByline(post));
    feedback.hidden = true;
    list.hidden = true;
    article.hidden = false;
    paintCounts(post);
    scroll.scrollTop = 0;
    if (trigger) back.focus({ preventScroll: true });
    else openDialog();
    try {
      if (pendingLikes.has(post.id)) await pendingLikes.get(post.id).catch(() => {});
      const data = await api(`/notices/${post.id}`, { signal: request.signal });
      if (detailRequest !== request || viewer() !== currentViewer || !(isOpen() || dialog.open)) return;
      applyLikes(post, data);
      applyReadStatus(post, data);
      title.textContent = data.title;
      message.innerHTML = markdown.render(data.body);
      markRead(post, currentViewer);
    } catch {
      if (detailRequest === request) setText(message, '공지를 불러오지 못했어요.');
    } finally {
      if (detailRequest === request) {
        detailRequest = null;
        paintCounts(post);
        paintBadge();
      }
    }
  }

  function showList(focus = false) {
    detailRequest?.abort();
    detailRequest = null;
    activePost = null;
    article.hidden = true;
    list.hidden = false;
    if (focus) {
      scroll.scrollTop = listTop;
      (returnTo?.isConnected ? returnTo : toggle).focus({ preventScroll: true });
    }
    returnTo = null;
  }

  function createEntry(post) {
    const row = document.createElement('li');
    const button = document.createElement('button');
    const heading = document.createElement('span');
    const title = document.createElement('span');
    const unread = document.createElement('span');
    const date = document.createElement('span');
    const stats = document.createElement('span');
    button.type = 'button';
    heading.className = 'bulletin-row-heading';
    unread.className = 'sr-only';
    setText(unread, '읽지 않음');
    heading.append(title, unread);
    date.className = 'bulletin-byline';
    date.append(...createByline(post));
    stats.className = 'bulletin-post-counts';
    button.append(heading, date, stats);
    button.addEventListener('click', () => showPost(post, button));
    row.append(button);
    return { post, row, button, date, stats, title, unread };
  }

  async function load(request) {
    const revision = likeRevision;
    try {
      const items = new Map();
      let page = 0;
      let result;
      do {
        result = await api('/notices', { query: { page, size: 100 }, signal: request.controller.signal });
        for (const item of result.notices) items.set(item.noticeId, item);
        page++;
      } while (page < result.totalPages);
      if (pending !== request || viewer() !== listViewer) return;

      const next = new Map();
      let newNotice = false;
      for (const [id, item] of items) {
        const entry = entries.get(id) ?? createEntry({ id, publishedAt: Date.parse(item.firstPublishedAt) });
        const { post } = entry;
        post.title = item.title;
        if (entry.title.textContent !== post.title) entry.title.textContent = post.title;
        if (!pendingLikes.has(id) && !(post.likeRevision > revision)) applyLikes(post, item);
        applyReadStatus(post, item);
        if (!entries.has(id) && rememberPublication(id, item.firstPublishedAt) && hasLoaded && isUnread(post)) {
          newNotice = true;
        }
        next.set(id, entry);
        paintCounts(post, entry);
      }
      const previous = [...entries.keys()];
      entries = next;
      if (previous.length !== next.size || [...next.keys()].some((id, index) => previous[index] !== id)) {
        const focused = document.activeElement;
        list.replaceChildren(...[...next.values()].map(entry => entry.row));
        if (list.contains(focused)) focused.focus({ preventScroll: true });
      }
      hasLoaded = true;
      retry.hidden = true;
      status.hidden = next.size > 0;
      setText(status, next.size ? '' : '등록된 공지가 없어요.');
      showUnreadOnEntry();
      paintBadge();
      if (newNotice) queueAlert();
      if (!subscribed && listViewer !== null && result.liveUpdates === true) {
        // Older servers reject unknown STOMP subscriptions and may close the shared connection.
        stomp.subscribe(publicationTopic, receivePublication);
        subscribed = true;
      }
    } catch {
      if (pending !== request || hasLoaded) return;
      setText(status, '공지를 불러오지 못했어요.');
      retry.hidden = false;
    } finally {
      if (pending === request) pending = null;
    }
  }

  function refresh() {
    const currentViewer = viewer();
    if (currentViewer !== listViewer) {
      listViewer = currentViewer;
      pending?.controller.abort();
      pending = null;
      entries.clear();
      list.replaceChildren();
      hasLoaded = false;
      hideAlert();
      paintBadge();
    }
    if (pending) return pending.promise;
    if (!hasLoaded) {
      retry.hidden = true;
      status.hidden = false;
      setText(status, '공지를 불러오고 있어요.');
    }
    const request = { controller: new AbortController() };
    pending = request;
    request.promise = load(request);
    return request.promise;
  }

  function showUnreadOnEntry() {
    if (!entryPending) return;
    entryPending = false;
    const post = entries.values().next().value?.post;
    if (!post || !isUnread(post) || document.hidden || document.querySelector('dialog:modal')) return;
    onOpen();
    showPost(post);
  }

  function refreshWhenVisible() {
    if (document.hidden || !entered) return;
    showPendingAlert();
    refresh();
  }

  function enter() {
    if (entered) return Promise.resolve();
    entered = true;
    entryPending = !isOpen();
    setInterval(refreshWhenVisible, refreshMs);
    return refresh().finally(() => { entryPending = false; });
  }

  onLanguageChange(() => {
    for (const entry of entries.values()) {
      entry.date.replaceChildren(...createByline(entry.post));
      paintCounts(entry.post);
    }
    if (activePost) byline.replaceChildren(...createByline(activePost));
    paintBadge();
    if (!alert.hidden) typer.show(t(alertMessage), false);
  });

  function open() {
    onOpen();
    entryPending = false;
    flyout.hidden = false;
    flyout.inert = false;
    anchor.dataset.open = '';
    toggle.setAttribute('aria-expanded', 'true');
    showList();
    hideAlert();
    refresh();
  }

  function collapseFlyout() {
    flyout.inert = true;
    delete anchor.dataset.open;
    toggle.setAttribute('aria-expanded', 'false');
  }

  function close(returnFocus = false) {
    if (!isOpen()) return;
    collapseFlyout();
    if (!dialog.open) showList();
    if (returnFocus) toggle.focus({ preventScroll: true });
  }

  toggle.addEventListener('click', () => isOpen() ? close() : open());
  retry.addEventListener('click', refresh);
  back.addEventListener('click', () => showList(true));
  expand.addEventListener('click', openDialog);
  dialog.addEventListener('close', () => {
    const openedOnEntry = !returnTo;
    showList();
    scroll.append(article);
    if (openedOnEntry) onEntryClose();
    else toggle.focus({ preventScroll: true });
  });
  document.addEventListener('pointerdown', event => {
    if (!dialog.open && !anchor.contains(event.target)) close();
  });
  document.addEventListener('close', showPendingAlert, true);
  document.addEventListener('visibilitychange', refreshWhenVisible);
  stomp.onConnection(connected => {
    if (connected && entered) refresh();
  });
  window.addEventListener('storage', event => {
    if (event.key !== readStorage && event.key !== null) return;
    anonymousReads = readAnonymousNotices();
    for (const { post } of entries.values()) paintCounts(post);
    paintBadge();
  });
  return { isOpen, close, enter };
}
