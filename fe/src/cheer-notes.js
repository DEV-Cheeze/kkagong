import { cheerMessages, cheerPapers } from './cheer-note-design.js';
import { localizedDate, onLanguageChange, setText, t } from './localization.js';
import { attachCheerPagePeel } from './cheer-page-peel.js';
import { createSpeechTyper } from './speech-text.js';

const sentDate = localizedDate({ dateStyle: 'medium', timeStyle: 'short' });
const arrivalDuration = 2500;
const confirmationDuration = 3400;
export const cheerSendCooldownMs = 30_000;

function attachCheerConfirmation(announce) {
  const get = id => document.getElementById(id);
  const focusScreen = get('timer-focus-screen');
  const focusAnnouncement = get('focus-cheer-announcement');
  const focusCheer = get('focus-screen-cheer');
  const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const panels = Array.from(document.querySelectorAll('.cheer-confirmation'), panel => ({
    panel,
    typer: createSpeechTyper(panel.firstElementChild, panel.lastElementChild)
  }));
  let confirmation;
  let timeout;
  let focusEffect;
  let focusTitleAnimation;

  function clear() {
    clearTimeout(timeout);
    confirmation = undefined;
    for (const { panel, typer } of panels) {
      panel.hidden = true;
      typer.cancel();
    }
    focusCheer.hidden = true;
    focusTitleAnimation?.cancel();
    focusTitleAnimation = undefined;
    focusEffect?.remove();
    focusEffect = undefined;
    focusAnnouncement.textContent = '';
  }

  function render(animate) {
    const { title, name, inFocus, messageId } = confirmation;
    const message = t(title, { name });
    if (inFocus && messageId) {
      setText(get('focus-screen-cheer-title'), cheerMessages[messageId].label);
      get('focus-screen-cheer-sender').textContent = name;
      focusCheer.hidden = false;
      if (animate) {
        get('focus-screen-cheer-icon').replaceChildren(createCheerMessageIcon(messageId));
        focusEffect = showCheerArrival(focusCheer.parentElement, messageId);
        if (!reduceMotion.matches) {
          focusTitleAnimation = focusCheer.animate([
            { opacity: 0, translate: '0 4px' },
            { opacity: 1, translate: '0 0', offset: .08 },
            { opacity: 1, translate: '0 0', offset: .92 },
            { opacity: 0, translate: '0 0' }
          ], { duration: confirmationDuration, fill: 'both' });
        }
      }
    } else {
      const { panel, typer } = panels.find(({ panel }) => focusScreen.contains(panel) === inFocus);
      panel.hidden = false;
      typer.show(message, animate);
    }
    if (inFocus) {
      setText(focusAnnouncement, messageId ? `${message} ${t(cheerMessages[messageId].label)}` : message);
    } else announce(message);
  }

  onLanguageChange(() => { if (confirmation) render(false); });
  focusScreen.addEventListener('close', () => {
    if (!focusScreen.open && confirmation?.inFocus) clear();
  });
  return (title, name, messageId) => {
    clear();
    const inFocus = focusScreen.open && !focusScreen.hasAttribute('data-closing');
    confirmation = { title, name, inFocus, messageId };
    render(true);
    timeout = setTimeout(clear, confirmationDuration);
    return inFocus;
  };
}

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

function showCheerArrival(host, messageId) {
  const effect = document.createElement('span');
  effect.className = 'cheer-arrival is-arriving';
  effect.setAttribute('aria-hidden', 'true');
  effect.style.setProperty('--cheer-arrival-duration', `${arrivalDuration}ms`);
  for (let index = 0; index < 5; index++) {
    const image = createCheerMessageIcon(messageId);
    image.classList.add('cheer-arrival-icon');
    image.loading = 'eager';
    effect.append(image);
  }
  host.append(effect);
  return effect;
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

export function attachCheerNotes({ accountId, nickname, onStack, onSend, onCooldownChange, announce, beforeRead, fallbackFocus }) {
  const get = id => document.getElementById(id);
  const reader = get('cheer-reader');
  const letter = get('cheer-letter');
  const under = get('cheer-letter-under');
  const corner = get('cheer-fold');
  const next = get('cheer-next');
  const remaining = get('cheer-remaining');
  const showConfirmation = attachCheerConfirmation(announce);
  const arrivalHosts = ['.timer-dock-controls', '#timer-notebook'].map(selector => {
    const host = document.querySelector(selector);
    host.classList.add('cheer-timer-host');
    return host;
  });
  let key;
  let inbox = { notes: [], seen: [] };
  let readNote;
  let previewedNote;
  let arrivalTimeout;
  let sending = false;
  let sendCooldown;

  function cooldownKey() {
    const id = accountId();
    return id == null ? null : `kkagong-cheer-send-until-v1/${id}`;
  }

  function cooldownUntil() {
    const storageKey = cooldownKey();
    const local = sendCooldown?.key === storageKey ? sendCooldown.until : 0;
    if (!storageKey) return local;
    try {
      const stored = Number(localStorage.getItem(storageKey));
      return Number.isFinite(stored) ? Math.max(local, stored) : local;
    } catch { return local; }
  }

  function startCooldown(storageKey) {
    const until = Date.now() + cheerSendCooldownMs;
    sendCooldown = { key: storageKey, until };
    if (!storageKey) return;
    try { localStorage.setItem(storageKey, String(until)); } catch { /* Keep the cooldown in this tab. */ }
  }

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
    if (event.key === cooldownKey()) onCooldownChange?.();
    if (event.key !== key || key == null) return;
    const saved = loadInbox(key);
    if (saved) { inbox = saved; renderInbox(); }
  });
  refresh();

  return {
    refresh, openInbox, cooldownUntil,
    async send({ id, nickname: recipient }, messageId) {
      if (sending) throw new Error('쪽지를 보내고 있어요.');
      if (cooldownUntil() > Date.now()) return false;
      const storageKey = cooldownKey();
      sending = true;
      try {
        await onSend(id, messageId, 'sticky');
      } catch (error) {
        if (error.status !== 429) throw error;
        if (cooldownUntil() <= Date.now()) startCooldown(storageKey);
        return false;
      } finally {
        sending = false;
      }
      startCooldown(storageKey);
      showConfirmation('{name}님에게 마음을 전했어요.', recipient);
      return true;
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
      const inFocus = showConfirmation('{name}님이 응원을 보냈어요!', note.sender, note.messageId);
      if (inFocus || arrivalTimeout) return;
      const effects = arrivalHosts.map(host => showCheerArrival(host, note.messageId));
      arrivalTimeout = setTimeout(() => {
        for (const effect of effects) effect.remove();
        arrivalTimeout = undefined;
      }, arrivalDuration);
    }
  };
}
