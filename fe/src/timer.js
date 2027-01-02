import { cloneLocalized, onLanguageChange, setAttribute, setText, t } from './localization.js';
import { attachTimerNotifications } from './timer-notifications.js';
import { attachTimerSettings, validDuration } from './timer-settings.js';
import { createFocusHistory, focusDay } from './focus-history.js';
import { guestSettings } from './guest-api.js';
import { connectTimer, timerDurations, timerSettingsRequest, validTimerDurations } from './timer-api.js';

const PHASES = {
  focus: { duration: 25 * 60_000, label: '집중' },
  short: { duration: 5 * 60_000, label: '짧은 휴식' },
  long: { duration: 15 * 60_000, label: '긴 휴식' }
};
const PHASE_CHIMES = {
  focus: [
    { frequency: 587.33, offset: 0, decay: .54 },
    { frequency: 739.99, offset: .12, decay: .54 },
    { frequency: 880, offset: .24, decay: .54 }
  ],
  short: [
    { frequency: 659.25, offset: 0, decay: .43 },
    { frequency: 739.99, offset: .16, decay: .49 }
  ],
  long: [
    { frequency: 880, offset: 0, decay: .45 },
    { frequency: 739.99, offset: .142, decay: .49 },
    { frequency: 587.33, offset: .3, decay: .54 }
  ]
};
const STORE = 'sweetsants-timer-v1';
const CHIME_VOLUME_STORES = ['kkagong-timer-chime-volumes-v3', 'kkagong-timer-chime-volumes-v2', 'kkagong-timer-chime-volumes-v1'];
const CHIME_REFERENCE_VOLUME = 25;
const FOCUS_PER_CYCLE = 4;
const DEFAULT_DURATIONS = Object.fromEntries(Object.entries(PHASES).map(([phase, { duration }]) => [phase, duration]));

function localDay(stamp = Date.now()) {
  return new Date(focusDay(stamp) * 86_400_000).toISOString().slice(0, 10);
}

function formatTimer(seconds) {
  return String(Math.floor(seconds / 60)).padStart(2, '0') + ':' + String(seconds % 60).padStart(2, '0');
}

function readState() {
  const initial = {
    phase: 'focus', remaining: DEFAULT_DURATIONS.focus, total: DEFAULT_DURATIONS.focus,
    end: 0, count: 0, day: localDay(), sound: true, durations: DEFAULT_DURATIONS, autoStart: false
  };
  try {
    const saved = JSON.parse(localStorage.getItem(STORE));
    if (!saved || !Object.hasOwn(PHASES, saved.phase)) return initial;
    const durations = Object.fromEntries(Object.entries(DEFAULT_DURATIONS).map(([phase, fallback]) => {
      const duration = saved.durations?.[phase];
      return [phase, validDuration(duration) ? duration : fallback];
    }));
    const total = validDuration(saved.total) ? saved.total : durations[saved.phase];
    return {
      phase: saved.phase,
      remaining: Number.isFinite(saved.remaining) ? Math.max(0, Math.min(total, saved.remaining)) : total,
      total,
      end: Number.isFinite(saved.end) && saved.end > 0 ? saved.end : 0,
      count: Number.isSafeInteger(saved.count) && saved.count >= 0 ? saved.count : 0,
      day: /^\d{4}-\d{1,2}-\d{1,2}$/.test(saved.day)
        ? saved.day.split('-').map(part => part.padStart(2, '0')).join('-') : localDay(),
      sound: saved.sound !== false,
      durations,
      autoStart: saved.autoStart === true,
      browserPhase: saved.browserPhase === true,
      customSettings: saved.customSettings === true,
      startGuide: typeof saved.startGuide === 'boolean' ? saved.startGuide : undefined,
      lastCompletedInterval: saved.lastCompletedInterval
    };
  } catch {
    return initial;
  }
}

function readChimeVolumes() {
  let saved;
  let divisor = 1;
  try {
    for (const [index, key] of CHIME_VOLUME_STORES.entries()) {
      const stored = localStorage.getItem(key);
      if (stored === null) continue;
      saved = JSON.parse(stored);
      divisor = 2 ** index;
      break;
    }
  } catch {}
  return Object.fromEntries(Object.keys(PHASES).map(phase => {
    const volume = saved?.[phase];
    if (!Number.isFinite(volume)) return [phase, CHIME_REFERENCE_VOLUME];
    const clamped = Math.min(100, Math.max(0, volume));
    return [phase, Math.round(clamped / divisor)];
  }));
}

function buildChimeControls(container) {
  const template = document.getElementById('timer-chime-control-template');
  const row = cloneLocalized(template);
  const phase = row.querySelector('select');
  const volume = row.querySelector('input');
  const level = row.querySelector('output');
  const button = row.querySelector('.timer-chime-preview');
  const volumeButton = row.querySelector('.timer-chime-volume-button');
  const popup = row.querySelector('.timer-chime-popover');
  const volumeLabel = row.querySelector('label');
  volume.id = `${container.id}-volume`;
  popup.id = `${volume.id}-popup`;
  volumeLabel.htmlFor = volume.id;
  level.setAttribute('for', volume.id);
  volumeButton.setAttribute('popovertarget', popup.id);
  container.append(row);
  return { phase, volume, level, button, volumeLabel, volumeButton };
}

export function attachTimer({ onActivity, announce, stomp, onError, firstVisit = false }) {
  const get = id => document.getElementById(id);
  const dockCycleMeter = get('dock-cycle-meter');
  const dockCycleMarks = [...dockCycleMeter.children];
  const nodes = {
    displays: ['timer-display', 'dock-time'].map(get),
    focusTime: get('focus-screen-time'),
    focusFeedback: get('focus-timer-feedback'),
    progress: get('timer-progress'),
    dockMeter: get('dock-meter'),
    statuses: ['timer-status', 'dock-status', 'focus-screen-state'].map(get),
    notebook: get('timer-notebook'),
    phaseLabels: ['timer-mode', 'dock-mode', 'focus-screen-mode'].map(get),
    dockStart: get('dock-start'),
    focusScreen: get('timer-focus-screen'),
    cycleCount: get('focus-cycle-count'),
    cycleMarks: [[...get('focus-cycle-marks').children], dockCycleMarks],
    summaryCount: get('today-sessions').querySelector('strong'),
    startLabels: ['timer-start-label', 'focus-screen-start-label'].map(get),
    focusSound: get('focus-timer-sound'),
    audioPreviews: [
      buildChimeControls(get('timer-chime-controls')),
      buildChimeControls(get('focus-timer-chime-controls'))
    ],
    modes: [...document.querySelectorAll('[data-phase]')]
  };
  const buttonsFor = action => [...document.querySelectorAll('[data-timer-action="' + action + '"]')];
  const actions = { start: buttonsFor('start'), pause: buttonsFor('pause'), stop: buttonsFor('stop'), skip: buttonsFor('skip') };
  const state = readState();
  const dock = get('timer-dock');
  const otherDockActions = dock.querySelector('.dock-extra-actions');
  state.startGuide ??= firstVisit && !state.end && state.remaining === state.total && !state.count;
  const history = createFocusHistory();
  const cupHistory = createFocusHistory('kkagong-server-focus-segment:');
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  let audio;
  let lastControls = '';
  let lastSeconds;
  let lastEnd;
  let lastMeterTotal;
  let lastMeterRemaining;
  let enabled = false;
  let busy = false;
  let remote;
  let serverFocusStart = 0;
  let endRefreshAt = 0;
  let muted = false;
  let previewing = false;
  let chimeVolumes = readChimeVolumes();

  const usesServer = () => enabled && !state.browserPhase && !state.customSettings;
  const isFocusReady = () => remote?.phase === 'focus' && remote.status === 'READY';
  function showError(error) {
    const message = error?.message || '타이머 상태를 확인하지 못했어요.';
    if (nodes.focusScreen.open) {
      setText(nodes.focusFeedback, message);
      nodes.focusFeedback.hidden = false;
    }
    onError(message);
  }
  const server = connectTimer(stomp, applyServerState, showError);

  function save() {
    try {
      const stored = usesServer() ? {
        ...state, phase: 'focus', end: 0, total: state.durations.focus, remaining: state.durations.focus
      } : state;
      localStorage.setItem(STORE, JSON.stringify(stored));
    } catch {
      // The timer works in memory when the browser disables local storage.
    }
  }

  async function prepareAudio() {
    if (!audio && window.AudioContext) audio = new AudioContext();
    if (audio?.state === 'suspended') await audio.resume();
  }

  function chime(phase) {
    const volume = chimeVolumes[phase] / CHIME_REFERENCE_VOLUME;
    if (!volume) return true;
    if (audio?.state !== 'running' || muted) return false;
    const start = audio.currentTime;
    const baseline = .0001 * volume;
    for (const { frequency, offset, decay } of PHASE_CHIMES[phase]) {
      const when = start + offset;
      const oscillator = audio.createOscillator();
      const gain = audio.createGain();
      oscillator.type = 'sine';
      oscillator.frequency.value = frequency;
      gain.gain.setValueAtTime(baseline, when);
      gain.gain.exponentialRampToValueAtTime(.093 * volume, when + .026);
      gain.gain.exponentialRampToValueAtTime(baseline, when + decay);
      oscillator.connect(gain).connect(audio.destination);
      oscillator.start(when);
      oscillator.stop(when + decay + .01);
    }
    return true;
  }

  function runningFocus(now) {
    return !usesServer() && state.phase === 'focus' && state.end
      ? { start: state.end - state.remaining, end: Math.min(state.end, now) }
      : null;
  }

  function serverFocusSince(start, now = Date.now()) {
    const running = serverFocusStart && remote?.phase === 'focus' && remote.status === 'RUNNING'
      ? { start: serverFocusStart, end: Math.min(remote.end, now) } : null;
    return cupHistory.elapsedSince(start, now, running);
  }

  const notify = attachTimerNotifications();

  function announceCompletion(phase, next, id) {
    const message = phase !== 'focus' ? '휴식이 끝났어요. 다시 집중할 수 있어요.'
      : next === 'long' ? '집중을 완료했어요. 긴 휴식 시간이에요.' : '집중을 완료했어요. 짧게 쉬어가세요.';
    announce(message);
    notify(message, id);
  }

  function notifyMode(phase, id) {
    notify(t('{phase} 모드로 넘겼어요.', { phase: t(PHASES[phase].label) }), id);
  }

  function applyServerState(next) {
    const previous = remote;
    const now = Date.now();
    const changedInterval = previous?.intervalId !== next.intervalId || next.status !== 'RUNNING';
    const completed = changedInterval && previous?.status === 'RUNNING'
      && previous.end <= now + 300 && previous.phase !== next.phase;
    if (serverFocusStart && changedInterval) {
      cupHistory.record({ start: serverFocusStart, end: Math.min(previous.end, now) }, completed);
      serverFocusStart = 0;
    }
    if (!serverFocusStart && next.status === 'RUNNING' && next.phase === 'focus') serverFocusStart = now;
    remote = next;
    if (!usesServer()) return;
    // The server anchors automatic starts to the previous phase's scheduled end.
    const autoStarted = changedInterval && previous?.status === 'RUNNING' && previous.phase !== next.phase
      && next.status === 'RUNNING' && next.end > now && next.serverEnd - next.total === previous.serverEnd;
    if (state.sound && (autoStarted || (completed && next.status === 'READY'))) {
      chime(next.phase);
    }
    if (completed) {
      if (previous.phase === 'focus') {
        const saved = readState();
        const day = localDay(previous.end);
        state.count = saved.day === day ? saved.count : 0;
        if (saved.lastCompletedInterval !== previous.intervalId) state.count++;
        state.day = day;
        state.lastCompletedInterval = previous.intervalId;
      }
      announceCompletion(previous.phase, next.phase, 'server-' + previous.intervalId);
      save();
    } else if (previous && previous.phase !== next.phase) {
      const id = previous.intervalId ?? next.intervalId;
      if (id) notifyMode(next.phase, 'server-' + id);
    }
    const { phase, total, remaining, end } = next;
    Object.assign(state, { phase, total, remaining, end });
    paint(now);
  }

  function rejoinServer() {
    if (!enabled || state.customSettings || !state.browserPhase || state.end || state.remaining < state.total) return;
    if (remote?.status !== 'READY' || remote.phase !== state.phase || state.total !== remote.total) return;
    state.browserPhase = false;
    applyServerState(remote);
  }

  function select(phase, now = Date.now(), completed = false) {
    history.record(runningFocus(now), completed);
    state.phase = phase;
    state.remaining = state.total = state.durations[phase];
    state.end = 0;
  }

  function advance(completed, now) {
    const longBreak = completed && state.count % FOCUS_PER_CYCLE === 0;
    const next = state.phase === 'focus' ? (longBreak ? 'long' : 'short') : 'focus';
    select(next, now, completed);
    return next;
  }

  function sync(now = Date.now()) {
    let changed = false;
    if (!usesServer() && state.end && now >= state.end) {
      const finishedPhase = state.phase;
      const finishedEnd = state.end;
      const finishedOn = localDay(finishedEnd);
      const finishedFocus = state.phase === 'focus';
      if (finishedFocus) {
        state.count = state.day === finishedOn ? state.count + 1 : 1;
        state.day = finishedOn;
      }
      const next = advance(finishedFocus, state.end);
      if (state.autoStart) state.end = now + state.remaining;
      if (state.sound) chime(next);
      announceCompletion(finishedPhase, next, 'local-' + finishedPhase + '-' + finishedEnd);
      rejoinServer();
      changed = true;
    }
    const today = localDay(now);
    if (state.day !== today) {
      state.day = today;
      state.count = 0;
      changed = true;
    }
    if (changed) save();
  }

  function paintFocusTime(time, animate) {
    const display = nodes.focusTime;
    if (display.childElementCount !== time.length) {
      display.replaceChildren(...Array.from(time, character => {
        const digit = document.createElement('span');
        digit.textContent = character;
        return digit;
      }));
      return;
    }
    for (const [index, digit] of [...display.children].entries()) {
      if (digit.textContent === time[index]) continue;
      digit.textContent = time[index];
      if (animate) {
        digit.animate([{ opacity: .65, transform: 'translateY(4px)' }, { opacity: 1, transform: 'translateY(0)' }],
          { duration: 150, easing: 'cubic-bezier(.2, .7, .3, 1)' });
      }
    }
  }

  function paint(now = Date.now()) {
    const serverManaged = usesServer();
    const expired = serverManaged && remote?.status === 'RUNNING' && state.end <= now;
    const next = expired && remote.next;
    const shownPhase = next ? next.phase : state.phase;
    const phase = PHASES[shownPhase];
    const end = next ? state.end + next.duration : state.end;
    const total = next ? next.duration : state.total;
    const running = end > now;
    const startedFirstFocus = state.startGuide && running && shownPhase === 'focus';
    const revealActions = startedFirstFocus && dock.hasAttribute('data-start-guide') && !reducedMotion.matches;
    if (startedFirstFocus) {
      state.startGuide = false;
      save();
    }
    const remaining = end ? Math.max(0, end - now) : state.remaining;
    const seconds = Math.ceil(remaining / 1000);
    if (seconds !== lastSeconds) {
      const time = formatTimer(seconds);
      for (const display of nodes.displays) display.textContent = time;
      const animate = running && state.end === lastEnd && seconds === lastSeconds - 1 &&
        nodes.focusScreen.open && !nodes.focusScreen.hasAttribute('data-closing') && !document.hidden && !reducedMotion.matches;
      paintFocusTime(time, animate);
    }
    lastSeconds = seconds;
    lastEnd = state.end;
    if (total !== lastMeterTotal || remaining !== lastMeterRemaining) {
      if (total !== lastMeterTotal) nodes.progress.max = total / 1000;
      nodes.progress.value = remaining / 1000;
      const remainingRatio = Math.min(1, remaining / total);
      nodes.dockMeter.style.transform = 'scaleX(' + remainingRatio + ')';
      dockCycleMeter.style.setProperty('--dock-elapsed', String(1 - remainingRatio));
      lastMeterTotal = total;
      lastMeterRemaining = remaining;
    }
    const paused = serverManaged ? remote?.status === 'PAUSED' : !running && state.remaining < state.total;
    const intro = state.startGuide && shownPhase === 'focus' && !running && !paused;
    const blocked = busy || expired || (serverManaged && !remote);
    const skipUnavailable = serverManaged && isFocusReady();
    const signature = [shownPhase, end, running, paused, blocked, skipUnavailable, serverManaged, state.count, state.sound, intro].join(',');
    if (signature === lastControls) return;
    lastControls = signature;
    for (const label of nodes.phaseLabels) setText(label, phase.label);
    const status = running ? '진행 중' : paused ? '일시 정지' : '대기';
    for (const label of nodes.statuses) setText(label, status);
    nodes.notebook.toggleAttribute('data-timer-running', running);
    const startLabel = paused ? '계속' : '시작';
    for (const label of nodes.startLabels) setText(label, startLabel);
    if (intro) dock.removeAttribute('data-start-reveal');
    dock.toggleAttribute('data-start-guide', intro);
    otherDockActions.inert = intro;
    if (revealActions) {
      dock.setAttribute('data-start-reveal', '');
      const animations = otherDockActions.getAnimations({ subtree: true });
      Promise.allSettled(animations.map(animation => animation.finished)).then(() => {
        dock.removeAttribute('data-start-reveal');
      });
    }
    setAttribute(nodes.dockStart, 'aria-label', intro ? '집중 시작하기' : startLabel);
    setAttribute(nodes.dockStart, 'data-tooltip', intro ? '집중 시작하기' : startLabel);
    for (const button of actions.start) button.disabled = blocked || running;
    for (const button of actions.pause) button.disabled = blocked || !running;
    for (const button of actions.stop) button.disabled = blocked || !running && !paused;
    for (const button of actions.skip) {
      button.disabled = blocked || skipUnavailable;
      setAttribute(button, 'data-tooltip', skipUnavailable ? '집중을 시작하면 스킵할 수 있어요.'
        : serverManaged ? '다음 구간 바로 시작' : '다음 모드로 넘기기');
    }
    nodes.focusSound.setAttribute('aria-pressed', String(state.sound));
    setText(nodes.summaryCount, '{count}회', { count: state.count });
    nodes.focusScreen.dataset.timerPhase = shownPhase;
    nodes.focusScreen.dataset.timerRunning = String(running);
    const cycleCount = state.count % FOCUS_PER_CYCLE;
    const cycleBreak = state.phase === 'long' && state.count > 0 && cycleCount === 0;
    const completed = cycleBreak ? FOCUS_PER_CYCLE : cycleCount;
    nodes.cycleCount.textContent = completed + ' / ' + FOCUS_PER_CYCLE;
    const modeLabel = t(phase.label);
    dockCycleMeter.setAttribute('aria-valuenow', String(completed));
    dockCycleMeter.setAttribute('aria-valuetext', completed + ' / ' + FOCUS_PER_CYCLE + ' · ' + modeLabel);
    setAttribute(dockCycleMeter, 'data-tooltip', '집중 사이클 {completed}/{total} · {mode}', {
      completed, total: FOCUS_PER_CYCLE, mode: modeLabel
    });
    const breakMark = shownPhase === 'focus' ? -1 : Math.max(0, completed - 1);
    for (const [index, mark] of dockCycleMarks.entries()) mark.toggleAttribute('data-break', index === breakMark);
    for (const marks of nodes.cycleMarks) {
      for (const [index, mark] of marks.entries()) {
        if (index < completed) mark.dataset.step = 'done';
        else if (index === completed && state.phase === 'focus') mark.dataset.step = 'current';
        else delete mark.dataset.step;
      }
    }
    for (const mode of nodes.modes) {
      mode.disabled = blocked;
      mode.setAttribute('aria-pressed', String(mode.dataset.phase === shownPhase));
    }
    onActivity(running ? (shownPhase === 'focus' ? 'focus' : 'break') : 'idle', end,
      shownPhase === 'focus' && (running || paused));
  }

  function refresh() {
    const now = Date.now();
    sync(now);
    const due = remote?.status === 'RUNNING' && now >= remote.end;
    if (usesServer() && (due || !stomp.connected) && now >= endRefreshAt) {
      endRefreshAt = now + (due ? 2000 : 15_000);
      server.sync();
    }
    paint(now);
  }

  async function withServer(action) {
    if (busy) return;
    busy = true;
    nodes.focusFeedback.hidden = true;
    paint();
    try { await action(); } catch (error) { showError(error); }
    finally { busy = false; paint(); }
  }

  function start() {
    const now = Date.now();
    sync(now);
    if (state.end) return;
    if (state.sound) prepareAudio().catch(() => {});
    if (usesServer()) {
      withServer(() => server.action(remote?.status === 'PAUSED' ? 'RESUME' : 'START'));
      return;
    }
    if (state.remaining <= 0) state.remaining = state.total;
    state.end = now + state.remaining;
    save();
    paint(now);
  }

  function pause() {
    if (usesServer()) { withServer(() => server.action('PAUSE')); return; }
    const now = Date.now();
    sync(now);
    if (!state.end) return;
    history.record(runningFocus(now), false);
    state.remaining = state.end - now;
    state.end = 0;
    save();
    paint(now);
  }

  function stop() {
    if (usesServer()) {
      withServer(async () => { await server.action('STOP'); announce('타이머를 종료했어요.'); });
      return;
    }
    const now = Date.now();
    sync(now);
    select(state.phase, now);
    rejoinServer();
    save();
    paint();
    announce('타이머를 종료했어요.');
  }

  function skip() {
    if (usesServer()) {
      if (remote && !isFocusReady()) withServer(() => server.action('SKIP'));
      return;
    }
    const now = Date.now();
    const phase = state.phase;
    sync(now);
    if (phase !== state.phase) {
      paint();
      return;
    }
    const next = advance(false, now);
    rejoinServer();
    save();
    paint();
    announce(t('{phase} 모드로 넘겼어요.', { phase: t(PHASES[next].label) }));
    notifyMode(next, 'manual-' + now + '-' + next);
  }

  for (const [name, handler] of Object.entries({ start, pause, stop, skip })) {
    for (const button of actions[name]) button.addEventListener('click', handler);
  }
  async function saveSound(sound) {
    if (sound === state.sound) return;
    if (enabled) {
      const data = await guestSettings('audio-settings', { endSoundEnabled: sound });
      state.sound = data.endSoundEnabled;
    } else state.sound = sound;
    save();
  }

  async function toggleSound() {
    const sound = !state.sound;
    if (sound) prepareAudio().catch(() => {});
    if (enabled) return withServer(() => saveSound(sound));
    await saveSound(sound);
    paint();
  }

  function setPreviewDisabled(disabled) {
    previewing = disabled;
    for (const { button, phase } of nodes.audioPreviews) button.disabled = previewing || !chimeVolumes[phase.value];
  }

  async function previewSound(phase) {
    if (!chimeVolumes[phase]) return;
    if (muted) { onError('전체 소리가 꺼져 있어요.'); return; }
    setPreviewDisabled(true);
    try {
      await prepareAudio();
      if (!chime(phase)) throw new Error('Timer sound is unavailable');
      setTimeout(() => setPreviewDisabled(false), 900);
    } catch {
      setPreviewDisabled(false);
      announce('이 브라우저에서 타이머 소리를 재생할 수 없어요.');
    }
  }

  function paintChimeVolume({ phase, volume, level, button, volumeLabel, volumeButton }) {
    const value = chimeVolumes[phase.value];
    const label = PHASES[phase.value].label;
    volume.valueAsNumber = value;
    volume.style.setProperty('--sound-level', value + '%');
    level.textContent = value + '%';
    button.disabled = previewing || !value;
    setText(volumeLabel, '{sound} 볼륨', { sound: t(label) });
    setAttribute(volumeButton, 'aria-label', '{sound} 볼륨', { sound: t(label) });
    setAttribute(button, 'aria-label', '{sound} 미리듣기', { sound: t(label) });
  }

  nodes.focusSound.addEventListener('click', toggleSound);
  for (const view of nodes.audioPreviews) {
    const { button, phase, volume } = view;
    button.addEventListener('click', () => previewSound(phase.value));
    phase.addEventListener('change', () => paintChimeVolume(view));
    volume.addEventListener('input', () => {
      chimeVolumes[phase.value] = volume.valueAsNumber;
      try { localStorage.setItem(CHIME_VOLUME_STORES[0], JSON.stringify(chimeVolumes)); } catch {}
      for (const control of nodes.audioPreviews) if (control.phase.value === phase.value) paintChimeVolume(control);
    });
    paintChimeVolume(view);
  }
  function changeMode(phase) {
    const now = Date.now();
    sync(now);
    if (!Object.hasOwn(PHASES, phase) || state.phase === phase) return;
    if (usesServer()) {
      withServer(async () => {
        if (remote.status !== 'READY') await server.action('STOP');
        if (remote.status !== 'READY') return;
        state.browserPhase = true;
        select(phase);
        save();
        notifyMode(phase, 'manual-' + now + '-' + phase);
      });
      return;
    }
    select(phase, now);
    rejoinServer();
    save();
    paint();
    notifyMode(phase, 'manual-' + now + '-' + phase);
  }
  for (const mode of nodes.modes) mode.addEventListener('click', () => changeMode(mode.dataset.phase));

  async function saveTiming({ durations, autoStart }) {
    sync();
    let nextDurations = durations && { ...state.durations, ...durations };
    if (nextDurations && !validTimerDurations(nextDurations)) {
      throw new Error('타이머 시간은 1분 이상 180분 이하이며 짧은 휴식 ≤ 긴 휴식 ≤ 집중 순이어야 해요.');
    }
    if (enabled) {
      // A duration edit can move a legacy browser-only configuration to the server.
      const updatedDurations = state.customSettings ? nextDurations : durations;
      const saved = await server.settings(timerSettingsRequest({ durations: updatedDurations, autoStart }));
      if (durations || !state.customSettings) nextDurations = timerDurations(saved);
      state.autoStart = saved.autoTransition;
    } else if (autoStart !== undefined) {
      state.autoStart = autoStart;
    }
    if (!nextDurations) {
      save();
      return;
    }

    const wasLocal = !usesServer();
    const waiting = !state.end && state.remaining === state.total;
    state.durations = nextDurations;
    state.customSettings = false;
    if (enabled && wasLocal && !waiting) state.browserPhase = true;
    else if (waiting && !usesServer()) select(state.phase);
    else if (usesServer() && remote) applyServerState(remote);
    rejoinServer();
    save();
  }

  const { open: openSettings, close: closeSettings } = attachTimerSettings({
    readSettings() {
      const { phase, durations, autoStart, sound } = state;
      return { phase, durations, autoStart, sound };
    },
    async onSave({ durations, autoStart, sound }) {
      if (busy) throw new Error('타이머 변경을 처리하고 있어요.');
      if (sound && !state.sound) prepareAudio().catch(() => {});
      busy = true;
      paint();
      try {
        // Both endpoints update guest settings, so finish one PATCH before sending the next.
        const failures = [];
        if (durations || autoStart !== undefined) {
          await saveTiming({ durations, autoStart }).catch(error => failures.push(error));
        }
        if (sound !== undefined) await saveSound(sound).catch(error => failures.push(error));
        if (failures.length) throw failures[0];
      } finally {
        busy = false;
        paint();
      }
    }
  });

  window.addEventListener('storage', event => {
    if (CHIME_VOLUME_STORES.includes(event.key) || event.key === null) {
      chimeVolumes = readChimeVolumes();
      for (const view of nodes.audioPreviews) paintChimeVolume(view);
    }
    if (event.key !== STORE) return;
    Object.assign(state, readState());
    if (usesServer() && remote) applyServerState(remote);
    refresh();
  });
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && enabled) server.sync();
    refresh();
  });
  nodes.focusScreen.addEventListener('close', () => {
    if (!nodes.focusScreen.open) {
      nodes.focusFeedback.hidden = true;
      nodes.focusScreen.querySelector('.timer-chime-popover:popover-open')?.hidePopover();
    }
  });
  onLanguageChange(() => {
    for (const view of nodes.audioPreviews) paintChimeVolume(view);
    lastControls = '';
    paint();
  });
  setInterval(refresh, 250);
  if (state.startGuide) save();
  refresh();
  return {
    openSettings,
    closeSettings,
    connect(settings) {
      if (enabled) return;
      state.browserPhase ||= Boolean(state.end || state.remaining < state.total);
      state.customSettings ||= !validTimerDurations(state.durations);
      if (!state.customSettings) {
        state.durations = timerDurations(settings);
        state.autoStart = settings.autoTransition;
      }
      state.sound = settings.endSoundEnabled;
      muted = settings.masterMuted;
      enabled = true;
      server.enable();
      paint();
    },
    serverFocusSince,
    focusSince(start, now) { return history.elapsedSince(start, now, runningFocus(now)) + serverFocusSince(start, now); },
    focusDays(first, count, now = Date.now()) { return history.days(first, count, runningFocus(now)); }
  };
}
