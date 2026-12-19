import { setText } from './localization.js';
import { attachDurationWheel, formatWheelValue, isWheelValue } from './duration-wheel.js';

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
  const memo = get('timer-memo');
  const form = get('timer-settings');
  const title = get('timer-settings-title');
  const modeButtons = [...form.querySelectorAll('[data-duration-phase]')];
  const autoButton = get('timer-auto-start');
  const error = get('duration-error');
  let draft;
  let phase;
  let autoStart;

  const wheels = [...form.querySelectorAll('.duration-wheel')].map(node => {
    const unit = node.dataset.unit;
    const max = unit === 'minutes' ? MAX_MINUTES : MAX_SECONDS;
    const wheel = attachDurationWheel(node, max, value => {
      draft[phase][unit] = value;
      error.hidden = true;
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

  function paintSwitch() {
    autoButton.setAttribute('aria-checked', String(autoStart));
    setText(autoButton.querySelector('.switch-state'), autoStart ? '켬' : '끔');
  }

  for (const button of modeButtons) button.addEventListener('click', () => {
    for (const wheel of wheels) wheel.commit();
    selectPhase(button.dataset.durationPhase);
  });
  autoButton.addEventListener('click', () => {
    autoStart = !autoStart;
    paintSwitch();
  });

  function show(open) {
    form.hidden = !open;
    memo.hidden = open;
    notebook.toggleAttribute('data-editing', open);
    trigger.setAttribute('aria-expanded', String(open));
  }

  function close() {
    if (form.hidden) return false;
    for (const wheel of wheels) wheel.stop();
    show(false);
    trigger.focus();
    return true;
  }

  trigger.addEventListener('click', () => {
    if (close()) return;
    const settings = readSettings();
    draft = Object.fromEntries(Object.entries(settings.durations).map(([mode, duration]) => {
      const seconds = duration / 1000;
      return [mode, { minutes: formatWheelValue(Math.floor(seconds / 60)), seconds: formatWheelValue(seconds % 60) }];
    }));
    selectPhase(settings.phase);
    autoStart = settings.autoStart;
    paintSwitch();
    show(true);
    title.focus();
  });

  get('timer-settings-cancel').addEventListener('click', close);

  form.addEventListener('submit', async event => {
    event.preventDefault();
    const button = form.querySelector('[type="submit"]');
    if (button.disabled) return;
    for (const wheel of wheels) wheel.commit();
    const durations = {};
    for (const [mode, values] of Object.entries(draft)) {
      const invalid = wheels.find(({ unit, max }) => !isWheelValue(values[unit], max));
      const duration = (Number(values.minutes) * 60 + Number(values.seconds)) * 1000;
      if (invalid || !validDuration(duration)) {
        selectPhase(mode);
        const { input } = invalid ?? wheels[1];
        input.setAttribute('aria-invalid', 'true');
        input.focus();
        setText(error, invalid ? '분은 0~999, 초는 0~59 사이로 입력하세요.' : '시간을 1초 이상으로 설정하세요.');
        error.hidden = false;
        return;
      }
      durations[mode] = duration;
    }
    button.disabled = true;
    try {
      await onSave({ durations, autoStart });
      close();
    } catch (failure) {
      setText(error, failure.message || '타이머 설정을 저장하지 못했어요.');
      error.hidden = false;
    } finally {
      button.disabled = false;
    }
  });
  return close;
}
