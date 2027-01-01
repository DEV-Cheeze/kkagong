import { setText } from './localization.js';
import { attachDurationWheel, formatWheelValue, isWheelValue } from './duration-wheel.js';
import { copyProfilePage, curlProfilePage } from './profile-page-turn.js';

export const MAX_MINUTES = 999;
const MAX_SECONDS = 59;

export function validDuration(duration) {
  return Number.isInteger(duration) && duration >= 1000
    && duration <= (MAX_MINUTES * 60 + MAX_SECONDS) * 1000 && duration % 1000 === 0;
}

export function attachTimerSettings({ readSettings, onSave }) {
  const get = id => document.getElementById(id);
  const trigger = get('edit-timer');
  const notebook = get('timer-notebook');
  const pages = notebook.querySelector('.timer-book-pages');
  const overview = get('timer-overview');
  const form = get('timer-settings');
  const title = get('timer-settings-title');
  const modeButtons = [...form.querySelectorAll('[data-duration-phase]')];
  const autoButton = get('timer-auto-start');
  const soundButton = get('sound-toggle');
  const notice = get('timer-save-notice');
  const error = get('duration-error');
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const compact = window.matchMedia('(max-width: 625px), (max-height: 460px)');
  let draft;
  let savedSettings;
  let phase;
  let autoStart;
  let sound;
  let cancelTurn;

  const wheels = [...form.querySelectorAll('.duration-wheel')].map(node => {
    const unit = node.dataset.unit;
    const max = unit === 'minutes' ? MAX_MINUTES : MAX_SECONDS;
    const wheel = attachDurationWheel(node, max, value => {
      draft[phase][unit] = value;
      error.hidden = true;
      paintNotice();
    });
    return { unit, max, ...wheel };
  });

  function selectPhase(next) {
    phase = next;
    for (const button of modeButtons) button.setAttribute('aria-pressed', String(button.dataset.durationPhase === phase));
    for (const { unit, input, setValue } of wheels) {
      setValue(draft[phase][unit]);
      input.removeAttribute('aria-invalid');
    }
    error.hidden = true;
  }

  function readDuration(values) {
    const invalid = wheels.find(({ unit, max }) => !isWheelValue(values[unit], max));
    const duration = (Number(values.minutes) * 60 + Number(values.seconds)) * 1000;
    return { duration, invalid };
  }

  function durationsChanged() {
    return Object.entries(draft).some(([mode, values]) => {
      const { duration, invalid } = readDuration(values);
      return invalid || duration !== savedSettings.durations[mode];
    });
  }

  function paintNotice() {
    const changed = durationsChanged() || autoStart !== savedSettings.autoStart || sound !== savedSettings.sound;
    setText(notice, changed ? '변경사항을 적용하려면 저장을 눌러 주세요.' : '');
    return changed;
  }

  function paintToggle(button, pressed) {
    button.setAttribute('aria-pressed', String(pressed));
    setText(button, pressed ? '켜짐' : '꺼짐');
  }

  for (const button of modeButtons) button.addEventListener('click', () => {
    for (const wheel of wheels) wheel.commit();
    selectPhase(button.dataset.durationPhase);
  });
  autoButton.addEventListener('click', () => {
    autoStart = !autoStart;
    paintToggle(autoButton, autoStart);
    paintNotice();
  });
  soundButton.addEventListener('click', () => {
    sound = !sound;
    paintToggle(soundButton, sound);
    paintNotice();
  });

  function show(open, animate = true) {
    cancelTurn?.();
    cancelTurn = null;
    pages.removeAttribute('data-turning');
    const incoming = open ? form : overview;

    function finish() {
      cancelTurn = null;
      pages.removeAttribute('data-turning');
      pages.style.removeProperty('--timer-under-page-top');
      overview.removeAttribute('data-under-page');
      form.removeAttribute('data-under-page');
      form.inert = !open;
      overview.inert = open;
      trigger.setAttribute('aria-expanded', String(open));
      pages.scrollTop = 0;
      pages.inert = false;
      if (animate) (open ? title : trigger).focus({ preventScroll: true });
    }

    if (!animate || reducedMotion.matches) {
      finish();
      return;
    }

    if (compact.matches) {
      const outgoing = open ? overview : form;
      const angle = open ? -24 : 24;
      const transformOrigin = open ? 'left center' : 'right center';
      const duration = 320;
      const covered = open ? 'inset(0 0 0 100%)' : 'inset(0 100% 0 0)';
      pages.style.setProperty('--timer-under-page-top', `${pages.scrollTop}px`);
      const turn = outgoing.animate([
        { transformOrigin, transform: 'perspective(750px) rotateY(0)' },
        { transformOrigin, transform: `perspective(750px) rotateY(${angle}deg)`, opacity: .35 }
      ], { duration, easing: 'steps(9, end)', fill: 'both' });
      const reveal = incoming.animate([
        { clipPath: covered },
        { clipPath: covered, offset: .15 },
        { clipPath: 'inset(0)' }
      ], { duration, easing: 'ease-in-out', fill: 'both' });
      cancelTurn = () => {
        turn.onfinish = null;
        turn.cancel();
        reveal.cancel();
      };
      turn.onfinish = () => {
        cancelTurn();
        finish();
      };
    } else {
      const leaf = open ? overview.lastElementChild : form.firstElementChild;
      const previousPage = copyProfilePage(leaf);
      const width = leaf.getBoundingClientRect().width;
      cancelTurn = curlProfilePage(pages, width, width, open, finish, { previousPage, fixedSpread: true });
      if (cancelTurn) pages.dataset.turning = open ? 'forward' : 'back';
    }
    if (cancelTurn) {
      pages.inert = true;
      incoming.setAttribute('data-under-page', '');
      incoming.inert = false;
    } else finish();
  }

  function close(animate = true) {
    if (cancelTurn && animate) return true;
    const wasOpen = !form.inert;
    if (wasOpen) {
      form.querySelector('.timer-chime-popover:popover-open')?.hidePopover();
      for (const wheel of wheels) wheel.stop();
    }
    if (wasOpen || (!animate && cancelTurn)) show(false, animate);
    return wasOpen;
  }

  function open() {
    if (cancelTurn) return;
    if (!form.inert) {
      title.focus({ preventScroll: true });
      return;
    }
    savedSettings = readSettings();
    draft = Object.fromEntries(Object.entries(savedSettings.durations).map(([mode, duration]) => {
      const seconds = duration / 1000;
      return [mode, { minutes: formatWheelValue(Math.floor(seconds / 60)), seconds: formatWheelValue(seconds % 60) }];
    }));
    selectPhase(savedSettings.phase);
    autoStart = savedSettings.autoStart;
    sound = savedSettings.sound;
    paintToggle(autoButton, autoStart);
    paintToggle(soundButton, sound);
    paintNotice();
    show(true);
  }

  trigger.addEventListener('click', open);
  get('timer-settings-cancel').addEventListener('click', () => close());

  function refreshSavedSettings({ durations, ...options }) {
    const latest = readSettings();
    // Keep the draft's baseline for fields that were not submitted.
    if (durations) {
      savedSettings.durations = { ...savedSettings.durations };
      for (const mode of Object.keys(durations)) savedSettings.durations[mode] = latest.durations[mode];
    }
    for (const option of Object.keys(options)) savedSettings[option] = latest[option];
  }

  form.addEventListener('submit', async event => {
    event.preventDefault();
    const button = form.querySelector('[type="submit"]');
    if (button.disabled) return;
    for (const wheel of wheels) wheel.commit();
    const durations = {};
    for (const [mode, values] of Object.entries(draft)) {
      const { duration, invalid } = readDuration(values);
      if (invalid || !validDuration(duration)) {
        selectPhase(mode);
        const { input } = invalid ?? wheels[1];
        input.setAttribute('aria-invalid', 'true');
        input.focus();
        setText(error, invalid ? '분은 0~999, 초는 0~59 사이로 입력하세요.' : '시간을 1초 이상으로 설정하세요.');
        error.hidden = false;
        return;
      }
      if (duration !== savedSettings.durations[mode]) durations[mode] = duration;
    }
    if (!paintNotice()) {
      close();
      return;
    }
    const changes = {};
    if (Object.keys(durations).length) changes.durations = durations;
    if (autoStart !== savedSettings.autoStart) changes.autoStart = autoStart;
    if (sound !== savedSettings.sound) changes.sound = sound;
    const submittedDraft = draft;
    button.disabled = true;
    try {
      await onSave(changes);
      if (draft === submittedDraft && !form.inert) {
        refreshSavedSettings(changes);
        if (!paintNotice()) close();
      }
    } catch (failure) {
      if (draft === submittedDraft && !form.inert) {
        refreshSavedSettings(changes);
        paintNotice();
        setText(error, failure.message || '타이머 설정을 저장하지 못했어요.');
        error.hidden = false;
      }
    } finally {
      button.disabled = false;
    }
  });
  return { open, close };
}
