import { setAttribute, setText, t } from './localization.js';

const preference = 'kkagong-timer-notifications-v1';
const receipts = 'kkagong-timer-notifications-shown-v1';
const icon = new URL('./assets/kkagong_brand_logo.webp', import.meta.url).href;

export function attachTimerNotifications() {
  const toggle = document.getElementById('timer-browser-notifications');
  const feedback = document.getElementById('timer-notification-feedback');
  const secureContext = window.isSecureContext;
  const browser = secureContext ? window.Notification : undefined;
  let enabled = false;
  let registration;
  let shown = [];
  function readPreference() {
    try { enabled = localStorage.getItem(preference) === 'on'; } catch {}
  }

  function refresh() {
    const granted = browser?.permission === 'granted';
    const denied = browser?.permission === 'denied';
    toggle.disabled = !browser;
    if (denied) {
      const hint = '브라우저 사이트 설정에서 알림을 허용해 주세요.';
      toggle.setAttribute('aria-disabled', 'true');
      setAttribute(toggle, 'data-tooltip', hint);
      setAttribute(toggle, 'aria-description', hint);
    } else {
      for (const attribute of ['aria-disabled', 'data-tooltip', 'aria-description']) toggle.removeAttribute(attribute);
    }
    toggle.setAttribute('aria-pressed', String(enabled && granted));
    setText(toggle, enabled && granted ? '켜짐' : '꺼짐');
    const message = !secureContext ? '브라우저 알림은 HTTPS 또는 localhost에서 켤 수 있어요.'
      : !browser ? '이 브라우저에서는 타이머 알림을 사용할 수 없어요.' : '';
    setText(feedback, message);
    feedback.hidden = !message;
    if (enabled && granted && navigator.serviceWorker && !registration) {
      registration = navigator.serviceWorker.register(new URL('./timer-notification-worker.js', import.meta.url))
        .then(() => navigator.serviceWorker.ready).catch(() => null);
    }
  }

  toggle.addEventListener('click', async () => {
    if (!browser || browser.permission === 'denied' || toggle.disabled) return;
    toggle.disabled = true;
    try {
      if (enabled && browser.permission === 'granted') enabled = false;
      else if (browser.permission === 'granted' || await browser.requestPermission() === 'granted') enabled = true;
      else enabled = false;
      try { localStorage.setItem(preference, enabled ? 'on' : 'off'); } catch {}
      refresh();
    } catch {
      refresh();
      setText(feedback, '브라우저에서 알림 권한을 확인할 수 없어요.');
      feedback.hidden = false;
    }
  });
  window.addEventListener('storage', event => {
    if (event.key !== preference && event.key !== null) return;
    readPreference();
    refresh();
  });
  document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
  readPreference();
  refresh();

  async function deliver(message, id) {
    const worker = await registration;
    if (!enabled || browser?.permission !== 'granted') return;
    // The server can report the same phase transition to several open café tabs.
    try {
      const saved = JSON.parse(localStorage.getItem(receipts));
      if (Array.isArray(saved)) shown = saved;
    } catch {}
    if (shown.includes(id)) return;
    shown = [...shown.slice(-15), id];
    try { localStorage.setItem(receipts, JSON.stringify(shown)); } catch {}

    const title = t('까공 타이머');
    const options = { body: t(message), icon, tag: 'kkagong-timer-' + id, silent: true };
    if (worker) {
      try { await worker.showNotification(title, options); return; } catch {}
    }
    const notification = new browser(title, options);
    notification.onclick = () => { window.focus(); notification.close(); };
  }

  return (message, id) => {
    if (enabled && browser?.permission === 'granted') deliver(message, id).catch(() => {});
  };
}
