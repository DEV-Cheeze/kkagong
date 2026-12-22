import { api } from './api.js';
import { guestSettings } from './guest-api.js';

const phases = { FOCUS: 'focus', SHORT_BREAK: 'short', LONG_BREAK: 'long' };
const durationFields = { focus: 'focusSeconds', short: 'shortBreakSeconds', long: 'longBreakSeconds' };

export function timerDurations(settings) {
  return {
    focus: (settings.focusSeconds ?? settings.focusMinutes * 60) * 1_000,
    short: (settings.shortBreakSeconds ?? settings.shortBreakMinutes * 60) * 1_000,
    long: (settings.longBreakSeconds ?? settings.longBreakMinutes * 60) * 1_000
  };
}

function validServerDuration(ms) {
  return ms >= 60_000 && ms <= 180 * 60_000 && ms % 1_000 === 0;
}

export function validTimerDurations({ focus, short, long }) {
  return [focus, short, long].every(validServerDuration) && short <= long && long <= focus;
}

export function timerSettingsRequest({ durations = {}, autoStart }) {
  const body = {};
  for (const [phase, duration] of Object.entries(durations)) {
    body[durationFields[phase]] = duration / 1_000;
  }
  if (autoStart !== undefined) body.autoTransition = autoStart;
  return body;
}

export function connectTimer(stomp, receive, onError) {
  let latest;
  let revision = 0;
  let sequence = 0;
  let enabled = false;
  let pending;

  function accept(data) {
    const now = Date.now();
    const running = data.status === 'RUNNING';
    const serverEnd = running ? Date.parse(data.endsAt) : null;
    const end = running ? now + serverEnd - Date.parse(data.serverNow) : 0;
    const phase = phases[data.phase];
    if (!phase || (running && !Number.isFinite(end))) return;
    latest = {
      intervalId: data.intervalId ?? null, status: data.status, phase, total: data.durationMs, end, serverEnd,
      remaining: running ? Math.max(0, end - now) : data.remainingMs ?? data.durationMs,
      next: data.next && { phase: phases[data.next.phase], duration: data.next.durationMs }
    };
    receive(latest);
  }

  async function refresh() {
    if (!enabled) return;
    const seen = revision;
    const id = ++sequence;
    const data = await api('/timer');
    if (id === sequence && seen === revision) accept(data);
  }

  function sync() {
    if (!pending) {
      const request = refresh().catch(onError).finally(() => { if (pending === request) pending = null; });
      pending = request;
    }
    return pending;
  }

  stomp.subscribe('/user/queue/timer', event => {
    if (!enabled || event.type !== 'TIMER_STATE_CHANGED' || !event.data) return;
    revision++;
    if (event.data.status === 'PAUSED') refresh().catch(onError);
    else accept(event.data);
  });
  stomp.onConnection(connected => {
    if (connected) sync();
    else {
      sequence++;
      pending = null;
    }
  });
  return {
    enable() { enabled = true; sync(); },
    sync,
    get state() { return latest; },
    async action(action) {
      if (!latest) await refresh();
      if (!latest) throw new Error('타이머 상태를 확인하지 못했어요.');
      try {
        await api('/timer/actions', { method: 'POST', body: { action, intervalId: latest.intervalId } });
      } finally {
        // Reconcile on conflicts and lost responses before accepting another action.
        await refresh().catch(onError);
      }
    },
    async settings(body) {
      const data = await guestSettings('timer-settings', body);
      await refresh().catch(onError);
      return data;
    }
  };
}
