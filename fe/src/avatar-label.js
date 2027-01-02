import { statusLabels } from './guest-notebook.js';
import { getLanguage, t } from './localization.js';
import { focusLabel } from './profile-focus-calendar.js';

const taskPreviewLength = 10;
const segmenter = typeof Intl.Segmenter === 'function' ? new Intl.Segmenter() : null;
const tooltipActivities = { idle: '대기중', focus: '집중중', break: '휴식중' };

function span(className, parent) {
  const element = document.createElement('span');
  if (className) element.className = className;
  parent.append(element);
  return element;
}

export function createAvatarLabel(element) {
  element.replaceChildren();
  const task = span('avatar-task', element);
  const preview = span('avatar-task-preview', task);
  const track = span('avatar-task-track', task);
  const title = span('avatar-task-title', track);
  const row = span('avatar-label-row', element);
  const status = span('avatar-status', row);
  const dot = span('presence-dot', status);
  const name = span('avatar-label-name', row);
  const focus = span('avatar-focus-time', row);
  preview.setAttribute('aria-hidden', 'true');
  dot.setAttribute('aria-hidden', 'true');
  let previous;

  function setTask(value) {
    const letters = segmenter ? Array.from(segmenter.segment(value), part => part.segment) : Array.from(value);
    const long = letters.length > taskPreviewLength;
    task.hidden = !value;
    task.toggleAttribute('data-long', long);
    preview.hidden = !long;
    preview.textContent = long ? letters.slice(0, taskPreviewLength).join('') : '';
    title.textContent = value;
    if (long) task.style.setProperty('--task-slide-duration', Math.max(4, 2 + .29 * (letters.length - taskPreviewLength)) + 's');
  }

  return {
    element,
    update({ nickname, activity = 'idle', taskTitle = '', focusMs = 0 }, mode = 'details') {
      const details = mode === 'details';
      const language = getLanguage();
      const minutes = Math.floor(Math.max(0, focusMs) / 60_000);
      const publicTitle = details ? taskTitle : '';
      if (previous && previous.nickname === nickname && previous.activity === activity && previous.publicTitle === publicTitle
        && previous.minutes === minutes && previous.mode === mode && previous.language === language) return;
      if (previous?.publicTitle !== publicTitle) setTask(publicTitle);
      previous = { nickname, activity, publicTitle, minutes, mode, language };
      element.toggleAttribute('data-nameplate', details);
      element.toggleAttribute('data-report-pick', mode === 'report');
      status.hidden = focus.hidden = !details;
      status.dataset.activity = activity;
      const activityLabel = t(statusLabels[activity] ?? statusLabels.idle);
      name.textContent = mode === 'report' ? t('{name} 신고', { name: nickname }) : nickname;
      const duration = details ? focusLabel(minutes * 60_000, { showSeconds: false }) : '';
      focus.textContent = duration;
      if (element.tagName === 'BUTTON') {
        const action = mode === 'report' ? name.textContent : t('{name} 손님 메뉴 열기', { name: nickname });
        const focusCaption = t('집중 {duration}', { duration });
        const summary = details ? [action, activityLabel, focusCaption, publicTitle]
          .filter(Boolean).join(', ') : action;
        element.setAttribute('aria-label', summary);
        if (details) {
          const shortActivity = t(tooltipActivities[activity] ?? statusLabels.idle);
          element.dataset.tooltip = `${nickname}, ${shortActivity}, ${focusCaption}\n${t('클릭하여 손님 메뉴 열기')}`;
        } else delete element.dataset.tooltip;
      } else status.title = activityLabel;
    }
  };
}
