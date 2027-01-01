import { cheerMessages, cheerPapers } from './cheer-note-design.js';
import { localizedDate, onLanguageChange, setText, t } from './localization.js';
import { attachCheerPagePeel } from './cheer-page-peel.js';

const sentDate = localizedDate({ dateStyle: 'medium', timeStyle: 'short' });
function artwork(file, className, width, height = width) {
  const image = new Image(width, height);
  image.className = className;
  image.alt = '';
  image.draggable = false;
  image.loading = 'lazy';
  image.src = `./assets/cheer/${file}.png`;
  return image;
}

export function createCheerMessageIcon(id) {
  const image = artwork(`message-${id}`, 'cheer-message-icon', 32);
  image.classList.toggle('cheer-welcome-icon', id === 'welcome');
  return image;
}

function validNote(note) {
  return typeof note?.id === 'string' && typeof note.sender === 'string'
    && typeof note.sentAt === 'string' && Number.isFinite(Date.parse(note.sentAt))
    && Object.hasOwn(cheerMessages, note.messageId) && Object.hasOwn(cheerPapers, note.paperId);
}

function loadInbox(key) {
  try {
    const state = JSON.parse(localStorage.getItem(key));
    if (Array.isArray(state?.notes) && Array.isArray(state.seen)) {
      return { notes: state.notes.filter(validNote), seen: state.seen.filter(id => typeof id === 'string') };
    }
  } catch { /* This browser may restrict local storage. */ }
  return null;
}

export function attachCheerNotes({ accountId, nickname, onStack, onSend, announce, beforeRead, fallbackFocus }) {
  const get = id => document.getElementById(id);
  const reader = get('cheer-reader');
  const letter = get('cheer-letter');
  const under = get('cheer-letter-under');
  const corner = get('cheer-fold');
  const next = get('cheer-next');
  const remaining = get('cheer-remaining');
  let key;
  let inbox = { notes: [], seen: [] };
  let readNote;
  let previewedNote;

  function previewNext() {
    const note = inbox.notes[0];
    if (note === previewedNote) return;
    previewedNote = note;
    under.hidden = !note;
    if (note) renderLetter(note, under);
    else under.replaceChildren();
  }

  const peel = attachCheerPagePeel({
    letter, corner, hasNext: () => reader.open && Boolean(readNote && inbox.notes.length),
    preview: previewNext,
    clearPreview() {
      previewedNote = undefined;
      under.hidden = true;
      under.replaceChildren();
    },
    advance() { if (reader.open && readNote) showNext(); }
  });

  function refresh() {
    const id = accountId();
    const nextKey = id == null ? null : `kkagong-cheer-notes-v1/${id}`;
    if (nextKey !== key) {
      key = nextKey;
      inbox = (key && loadInbox(key)) || { notes: [], seen: [] };
      if (reader.open) reader.close();
    }
    renderInbox();
  }

  function saveInbox() {
    if (!key) return;
    try { localStorage.setItem(key, JSON.stringify(inbox)); } catch { /* Keep the inbox usable in this tab. */ }
  }

  function renderInbox() {
    const count = inbox.notes.length;
    setText(remaining, count ? '남은 쪽지 {count}장' : '쪽지를 모두 읽었어요.', { count });
    setText(next, count ? '다음 쪽지' : '덮기');
    if (!count && document.activeElement === corner) next.focus({ preventScroll: true });
    corner.hidden = count === 0;
    if (peel.active) previewNext();
    onStack(count > 0);
  }

  function renderLetter(note, target = letter) {
    const message = document.createElement('p');
    setText(message, cheerMessages[note.messageId].label);
    const metadata = document.createElement('footer');
    const from = document.createElement('span');
    const time = document.createElement('time');
    time.dateTime = note.sentAt;
    time.textContent = sentDate.format(new Date(note.sentAt));
    metadata.append(from, time);
    from.textContent = `From. ${note.sender}`;
    metadata.className = 'cheer-signature';
    const to = document.createElement('p');
    to.className = 'cheer-addressee';
    to.textContent = `To. ${nickname()}`;
    const body = document.createElement('div');
    body.className = 'cheer-preview';
    body.append(createCheerMessageIcon(note.messageId), message);
    target.replaceChildren(artwork('paper-sticky', 'cheer-paper-art', 144, 168), to, body, metadata);
  }

  function openInbox() {
    refresh();
    if (!inbox.notes.length || reader.open) return;
    beforeRead();
    reader.showModal();
    showNext();
    get('cheer-reader-title').focus();
  }

  function showNext() {
    readNote = inbox.notes.shift();
    if (!readNote) { reader.close(); return; }
    renderLetter(readNote);
    saveInbox();
    renderInbox();
  }

  reader.querySelector('[data-cheer-close]').addEventListener('click', () => reader.close());
  reader.addEventListener('click', event => { if (event.target === reader) reader.close(); });
  reader.addEventListener('cancel', peel.cancel);
  reader.addEventListener('close', () => {
    peel.cancel();
    readNote = null;
    fallbackFocus.focus({ preventScroll: true });
  });
  next.addEventListener('click', peel.turn);
  onLanguageChange(() => {
    peel.cancel();
    if (readNote) renderLetter(readNote);
  });
  window.addEventListener('storage', event => {
    if (event.key !== key || key == null) return;
    const saved = loadInbox(key);
    if (saved) { inbox = saved; renderInbox(); }
  });
  refresh();

  return {
    refresh, openInbox,
    async send({ id, nickname: recipient }, messageId) {
      await onSend(id, messageId, 'sticky');
      announce(t('{name}님에게 마음을 전했어요.', { name: recipient }));
    },
    receive(note) {
      refresh();
      if (!key || !validNote(note)) return;
      if (inbox.seen.includes(note.id) || inbox.notes.some(item => item.id === note.id)) return;
      inbox.notes.unshift(note);
      inbox.notes.sort((a, b) => Date.parse(b.sentAt) - Date.parse(a.sentAt));
      inbox.seen = [...inbox.seen.slice(-255), note.id];
      saveInbox();
      renderInbox();
      if (document.hidden) return;
      announce(t('{name}님이 응원을 보냈어요!', { name: note.sender }));
    }
  };
}
