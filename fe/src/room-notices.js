import { localizedDate, onLanguageChange, seatLabel, setAttribute, setText, t } from './localization.js';
import { api } from './api.js';
const STORE = 'sweetsants-notices-v1';
const DISPLAY_MS = 5000;
const HISTORY_LIMIT = 100;
const TYPES = {
  connected: { title: '연결 성공', message: '실시간으로 카페에 연결됐어요.', icon: '#task-check-glyph' },
  disconnected: { title: '연결 끊김', message: '카페 연결이 끊겼어요. 다시 연결을 시도하고 있어요.', icon: '#offline-glyph' },
  outage: { title: '서버 장애', message: '카페 서버에 연결할 수 없어요. 잠시 후 다시 연결할게요.', icon: '#outage-glyph' },
  announcement: { title: '서버 공지', icon: '#bell-glyph' },
  inquiry: { title: '문의', icon: '#bell-glyph' },
  report: { title: '신고', icon: '#bell-glyph' },
  sanction: { title: '이용 제한', icon: '#restriction-bell-glyph' },
  problem: { title: '요청을 처리하지 못했어요', icon: '#outage-glyph' },
  occupied: { title: '이미 사용 중인 좌석', icon: '#outage-glyph' }
};
const dateLabel = localizedDate({
  timeZone: 'Asia/Seoul', month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
});

function readArchive() {
  try {
    const stored = JSON.parse(localStorage.getItem(STORE));
    if (!Array.isArray(stored?.items) || !Array.isArray(stored.seen)) return null;
    return {
      items: stored.items.filter(item => item && Object.hasOwn(TYPES, item.type)
        && typeof item.message === 'string' && Number.isFinite(item.at) && Math.abs(item.at) <= 8.64e15).slice(0, HISTORY_LIMIT),
      seen: stored.seen.filter(id => typeof id === 'string').slice(0, HISTORY_LIMIT)
    };
  } catch {
    return null;
  }
}

function element(tag, className, text) {
  const node = document.createElement(tag);
  node.className = className;
  if (text) node.textContent = text;
  return node;
}

function glyph(icon, className) {
  const mark = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  mark.setAttribute('class', 'icon pixel-glyph ' + className);
  mark.setAttribute('aria-hidden', 'true');
  const use = document.createElementNS(mark.namespaceURI, 'use');
  use.setAttribute('href', icon);
  mark.append(use);
  return mark;
}

function noticeContent(item, archived) {
  const { title, icon } = TYPES[item.type];
  const body = element('span', 'notice-copy');
  const heading = element('span', 'notice-label');
  setText(heading, title);
  if (archived) {
    const time = element('time', 'notice-time', dateLabel.format(item.at));
    time.dateTime = new Date(item.at).toISOString();
    heading.append(time);
  }
  const message = element('span', 'notice-message');
  if (item.type === 'announcement' || item.type === 'occupied') message.textContent = item.message;
  else setText(message, item.message);
  body.append(heading, message);
  return [glyph(icon, 'notice-kind'), body];
}

export function attachRoomNotices({ onOpen, isGuest }) {
  const get = id => document.getElementById(id);
  const anchor = get('notice-anchor');
  const toggle = get('notice-toggle');
  const badge = get('notice-badge');
  const inbox = get('notice-inbox');
  const list = get('notice-archive');
  const empty = get('notice-empty');
  const toasts = get('notice-toasts');
  const pages = get('notice-pages');
  const listView = get('notice-list-view');
  const reportView = get('notice-report');
  const reportTitle = get('notice-report-title');
  const reportFeedback = get('notice-report-feedback');
  const reportRetry = get('notice-report-retry');
  const reportFields = get('notice-report-fields');
  const reportTime = get('notice-report-time');
  const reportResult = get('notice-report-result');
  const reportMessage = get('notice-report-message');
  let state = readArchive() ?? { items: [], seen: [] };
  let canSave = true;
  let pinned = false;
  let remoteItems = [];
  let remoteUnread = 0;
  let loading = false;
  let refreshAgain = false;
  let selectedReport;
  let reportRequest;
  let listTop = 0;
  const isOpen = () => !inbox.inert;
  const fetchNotifications = signal => api('/notifications', { query: { size: HISTORY_LIMIT }, signal });

  function save() {
    try {
      localStorage.setItem(STORE, JSON.stringify(state));
    } catch {
      // Keep receiving notices when storage is unavailable.
      canSave = false;
    }
  }

  function paint() {
    const count = state.items.filter(item => item.unread).length + remoteUnread;
    badge.hidden = count === 0;
    badge.textContent = count > 9 ? '9+' : String(count);
    setAttribute(toggle, 'aria-label', count ? '알림 보관함, 읽지 않은 알림 {count}개' : '알림 보관함', { count });
    if (!isOpen() || selectedReport) return;
    const items = [...state.items, ...remoteItems].sort((a, b) => b.at - a.at);
    empty.hidden = items.length > 0;
    list.replaceChildren(...items.map(item => {
      const row = element('li', 'notice-row');
      row.dataset.kind = item.type;
      if (item.type === 'report' && item.notificationId != null) {
        row.dataset.openable = '';
        const button = element('button', 'notice-row-button');
        button.type = 'button';
        button.dataset.notificationId = String(item.notificationId);
        button.append(...noticeContent(item, true), glyph('#next-glyph', 'notice-row-arrow'));
        button.addEventListener('click', () => openReport(item.notificationId));
        row.append(button);
      } else row.append(...noticeContent(item, true));
      return row;
    }));
  }

  function setRemoteItems(notifications) {
    remoteItems = notifications.map(item => ({
      notificationId: item.notificationId,
      type: item.type === 'NOTICE_PUBLISHED' ? 'announcement'
        : item.type.startsWith('INQUIRY_') ? 'inquiry' : item.type.startsWith('REPORT_') ? 'report' : 'sanction',
      message: item.message, at: Date.parse(item.createdAt), unread: !item.readAt
    }));
  }

  function renderReport(notification) {
    const { source, type } = notification;
    const resolved = type === 'REPORT_RESOLVED';
    setText(reportTitle, resolved ? '신고 처리 결과' : '신고 접수 내역');
    reportTime.dateTime = notification.createdAt;
    reportTime.textContent = dateLabel.format(Date.parse(notification.createdAt));
    get('notice-report-number-row').hidden = source?.reportId == null;
    get('notice-report-number').textContent = source?.reportId ?? '';
    const result = { ACTION_APPLIED: '조치 적용', NO_ACTION: '조치 없음' }[source?.resultType];
    setText(get('notice-report-state'), result ?? (resolved ? '처리 완료' : '접수'));
    reportMessage.textContent = source?.publicResult ?? '';
    reportResult.hidden = !source?.publicResult;
    reportFields.hidden = false;
    reportFeedback.hidden = Boolean(source);
    if (!source) setText(reportFeedback, '이 신고의 상세 정보를 열람할 수 없어요.');
  }

  async function loadReport() {
    const id = selectedReport;
    if (!id) return;
    reportRequest?.abort();
    const request = new AbortController();
    reportRequest = request;
    reportFields.hidden = reportResult.hidden = reportRetry.hidden = true;
    reportFeedback.hidden = false;
    setText(reportFeedback, '신고 내역을 불러오고 있어요.');
    try {
      const { notifications } = await fetchNotifications(request.signal);
      if (reportRequest !== request) return;
      setRemoteItems(notifications);
      const notification = notifications.find(item => item.notificationId === id);
      if (!notification?.type.startsWith('REPORT_')) {
        setText(reportFeedback, '신고 알림을 찾을 수 없어요.');
        return;
      }
      const reportId = notification.source?.reportId;
      const latest = notification.type === 'REPORT_RECEIVED' && reportId != null
        ? notifications.find(item => item.type === 'REPORT_RESOLVED' && item.source?.reportId === reportId) : null;
      renderReport(latest ?? notification);
    } catch (error) {
      if (reportRequest !== request) return;
      setText(reportFeedback, error.message || '신고 내역을 불러오지 못했어요.');
      reportRetry.hidden = false;
    } finally {
      if (reportRequest === request) reportRequest = null;
    }
  }

  function openReport(id) {
    selectedReport = id;
    pinned = true;
    listTop = pages.scrollTop;
    listView.hidden = true;
    reportView.hidden = false;
    setText(reportTitle, '신고 내역');
    pages.scrollTop = 0;
    reportTitle.focus({ preventScroll: true });
    loadReport();
  }

  function showList(restoreFocus = false) {
    if (!selectedReport) return;
    const id = selectedReport;
    selectedReport = null;
    reportRequest?.abort();
    reportRequest = null;
    reportMessage.textContent = '';
    reportView.hidden = true;
    listView.hidden = false;
    if (restoreFocus) {
      paint();
      pages.scrollTop = listTop;
      (list.querySelector(`[data-notification-id="${CSS.escape(String(id))}"]`) ?? toggle).focus({ preventScroll: true });
    }
  }

  async function refresh({ followUp = false } = {}) {
    if (!isGuest()) return;
    if (loading) {
      refreshAgain ||= followUp;
      return;
    }
    loading = true;
    try {
      if (isOpen()) {
        const { notifications } = await fetchNotifications();
        setRemoteItems(notifications);
        paint();
        if (isOpen()) {
          const unread = notifications.filter(item => !item.readAt);
          for (let index = 0; index < unread.length; index += 8) {
            if (!isOpen()) break;
            await Promise.allSettled(unread.slice(index, index + 8).map(item =>
              api(`/notifications/${item.notificationId}/read`, { method: 'PUT' })));
          }
        }
      }
      remoteUnread = (await api('/notifications/unread-count')).unreadCount;
      paint();
    } catch {
      // Keep the previous archive and unread count until the next refresh.
    } finally {
      loading = false;
      if (refreshAgain) {
        refreshAgain = false;
        refresh();
      }
    }
  }

  function markRead() {
    if (!isOpen() || !state.items.some(item => item.unread)) return;
    for (const item of state.items) item.unread = false;
    save();
  }

  function open() {
    if (isOpen()) return;
    onOpen();
    inbox.inert = false;
    anchor.dataset.open = '';
    toggle.setAttribute('aria-expanded', 'true');
    if (canSave) state = readArchive() ?? state;
    markRead();
    paint();
    refresh();
  }

  function close(returnFocus = false) {
    if (!isOpen()) return;
    inbox.inert = true;
    showList();
    delete anchor.dataset.open;
    pinned = false;
    toggle.setAttribute('aria-expanded', 'false');
    if (returnFocus) toggle.focus({ preventScroll: true });
  }

  function toast(item) {
    const notice = element('button', 'notice-toast');
    notice.type = 'button';
    notice.dataset.kind = item.type;
    setAttribute(notice, 'data-tooltip', '알림 닫기');
    notice.style.setProperty('--toast-lifetime', DISPLAY_MS + 'ms');
    const lifetime = element('span', 'notice-lifetime');
    lifetime.setAttribute('aria-hidden', 'true');
    lifetime.append(document.createElement('span'));
    notice.append(...noticeContent(item, false), lifetime);
    const dismiss = element('span', 'sr-only');
    setText(dismiss, '알림 닫기');
    notice.append(dismiss);
    const expiry = setTimeout(closeToast, DISPLAY_MS);
    notice.addEventListener('click', closeToast);
    toasts.append(notice);

    async function closeToast() {
      if (notice.inert) return;
      clearTimeout(expiry);
      notice.inert = true;
      await Promise.allSettled(notice.getAnimations().map(animation => animation.finished));
      notice.remove();
    }
    return closeToast;
  }

  function receive(type, details) {
    if (!Object.hasOwn(TYPES, type)) return;
    if (canSave) state = readArchive() ?? state;
    let message = TYPES[type].message;
    if (type === 'announcement') {
      if (typeof details?.id !== 'string' || !details.id || typeof details?.message !== 'string'
        || !details.message.trim() || state.seen.includes(details.id)) return;
      message = details.message.slice(0, 360);
      state.seen = [details.id, ...state.seen].slice(0, HISTORY_LIMIT);
    }
    const item = { type, message, at: Date.now(), unread: !isOpen() };
    state.items = [item, ...state.items].slice(0, HISTORY_LIMIT);
    save();
    paint();
    toast(item);
  }

  toggle.addEventListener('click', () => {
    if (pinned) {
      close();
      return;
    }
    pinned = true;
    open();
  });
  get('notice-report-back').addEventListener('click', () => showList(true));
  reportRetry.addEventListener('click', loadReport);
  anchor.addEventListener('pointerenter', event => {
    if (event.pointerType === 'mouse') open();
  });
  anchor.addEventListener('pointerleave', event => {
    if (event.pointerType === 'mouse' && !pinned && !inbox.contains(document.activeElement)) close();
  });
  anchor.addEventListener('focusout', event => {
    if (!pinned && !anchor.contains(event.relatedTarget) && !anchor.matches(':hover')) close();
  });
  document.addEventListener('pointerdown', event => {
    if (!anchor.contains(event.target)) close();
  });
  window.addEventListener('storage', event => {
    if (event.key !== STORE || !canSave) return;
    state = readArchive() ?? { items: [], seen: [] };
    markRead();
    paint();
  });
  document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
  onLanguageChange(() => {
    paint();
    if (selectedReport && !reportFields.hidden) reportTime.textContent = dateLabel.format(Date.parse(reportTime.dateTime));
  });
  paint();
  return {
    receive, isOpen, close, refresh,
    warn(message) { return toast({ type: 'problem', message }); },
    warnSeat(name) {
      toast({ type: 'occupied', message: t('{name}에는 이미 다른 손님이 앉아 있어요.', { name: seatLabel(name) }) });
    }
  };
}
