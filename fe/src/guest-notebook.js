import { cheerMessages } from './cheer-note-design.js';
import { localizedDate, onLanguageChange, setAttribute, setText, t } from './localization.js';
import { formatClock, seoulClock } from './atmosphere.js';
import { coffeeMenu } from './coffee-menu.js';
import { focusDay } from './focus-history.js';
import { attachFocusHeatmap, focusDateLabel, focusLabel, focusMonth } from './profile-focus-calendar.js';
import { paintFocusBadge } from './profile-focus-badge.js';
import { countFocusStreak, paintStreakBadge } from './profile-streak-badge.js';
import { createTaskRow } from './task-row.js';

export const statusLabels = {
  idle: '대기 중', focus: '집중 중', break: '휴식 중', away: '접속 종료', reconnecting: '연결 확인 중'
};
const dateLabel = localizedDate({ timeZone: 'Asia/Seoul', month: 'long', day: 'numeric' });

function fillList(template, list, count, summary, done) {
  const titles = summary?.items ?? [];
  const more = summary?.more ?? 0;
  setText(count, '{count}개', { count: titles.length + more });
  const rows = titles.map(title => {
    const row = createTaskRow(template, { title, done });
    row.classList.add('task-readonly');
    const checkbox = row.querySelector('input');
    checkbox.disabled = true;
    setAttribute(checkbox, 'aria-label', done ? '{task} 완료' : '{task} 미완료', { task: title });
    const pick = row.querySelector('.task-pick');
    pick.disabled = true;
    pick.hidden = done;
    for (const button of row.querySelectorAll('.task-edit, .task-trash')) button.remove();
    return row;
  });
  if (!rows.length || more > 0) {
    const note = document.createElement('li');
    note.className = 'task-empty';
    setText(note, rows.length ? '외 {count}개' : done ? '완료한 할 일이 없어요.' : '미완료 할 일이 없어요.', { count: more });
    rows.push(note);
  }
  list.replaceChildren(...rows);
}

export function attachGuestNotebook({ paintAvatar, onReport, onCheer, onClose, fallbackFocus }) {
  const get = id => document.getElementById(id);
  const dialog = get('guest-notebook');
  const name = get('guest-name');
  const socialBadge = get('guest-social-badge');
  const focusBadge = get('guest-focus-badge');
  const streakBadge = get('guest-streak-badge');
  const report = get('guest-report');
  const cheerForm = get('guest-cheer-form');
  const cheerMessage = get('guest-cheer-message');
  const cheerSend = get('guest-cheer-send');
  const cheerStatus = get('guest-cheer-status');
  let pendingCheer;
  for (const [id, message] of Object.entries(cheerMessages)) {
    const option = document.createElement('option');
    option.value = id;
    setText(option, message.label);
    cheerMessage.append(option);
  }
  cheerMessage.value = 'cheer';
  const portrait = get('guest-portrait');
  const activity = get('guest-activity');
  const activityText = get('guest-activity-label');
  const status = get('guest-loading');
  const details = get('guest-details');
  const time = get('guest-joined');
  const coffee = get('guest-coffee');
  const taskLists = get('guest-task-lists');
  const privateLists = get('guest-lists-private');
  const rowTemplate = get('task-row-template');
  const focusChart = get('guest-focus-chart');
  const focusUnavailable = get('guest-focus-unavailable');
  const monthTotal = get('guest-month-total');
  const dayDetail = get('guest-focus-day');
  const paintHeatmap = attachFocusHeatmap(get('guest-focus-heatmap'), get('guest-heatmap-label'), selectFocusDay);
  const paintPreviousHeatmap = attachFocusHeatmap(get('guest-prev-focus-heatmap'), get('guest-prev-heatmap-label'), selectFocusDay);
  let selected = '';
  let returnFocus;
  let stamp = '';
  let listsKey = '';
  let currentGuest;
  let selectedFocusDay;
  const focusByDay = new Map();
  dialog.querySelector('.guest-binding').append(
    ...Array.from({ length: 14 }, () => document.createElement('i'))
  );

  function showActivity(next) {
    const state = Object.hasOwn(statusLabels, next) ? next : 'idle';
    activity.dataset.activity = state;
    setText(activityText, statusLabels[state]);
  }

  function showSummary(guest) {
    name.textContent = guest.nickname;
    socialBadge.hidden = guest.socialVerified !== true;
    report.disabled = false;
    showActivity(guest.activity);
    const key = [guest.avatar, guest.activity, guest.drink].join(',');
    if (stamp !== key) {
      stamp = key;
      paintAvatar(portrait, guest);
    }
  }

  function selectFocusDay(day) {
    if (!focusByDay.has(day)) return;
    selectedFocusDay = day;
    const detail = t('집중 {duration}', { duration: focusLabel(focusByDay.get(day)) });
    dayDetail.textContent = focusDateLabel(day) + ' · ' + detail;
    dayDetail.hidden = false;
  }

  function showFocusHistory(dailyFocus) {
    focusByDay.clear();
    for (const entry of Array.isArray(dailyFocus) ? dailyFocus : []) {
      const time = Date.parse(entry?.date + 'T00:00:00Z');
      if (Number.isFinite(time) && Number.isFinite(entry?.focusMs) && entry.focusMs >= 0) {
        focusByDay.set(focusDay(time), entry.focusMs);
      }
    }
    const available = focusByDay.size > 0;
    focusChart.hidden = !available;
    monthTotal.hidden = !available;
    focusUnavailable.hidden = available;
    dayDetail.hidden = true;
    if (!available) {
      paintFocusBadge(focusBadge, 0);
      paintStreakBadge(streakBadge);
      return;
    }

    const now = Date.now();
    const today = focusDay(now);
    paintStreakBadge(streakBadge, countFocusStreak(today, day => focusByDay.get(day)));
    const getFocus = (first, count) => ({
      rows: Array.from({ length: count }, (_, index) => {
        const day = first + index;
        return { day, elapsed: focusByDay.get(day) ?? 0 };
      })
    });
    const month = focusMonth(today, getFocus, now);
    paintHeatmap(month, today);
    paintPreviousHeatmap(focusMonth(month.first - 1, getFocus, now), today);
    monthTotal.textContent = focusLabel(month.elapsed);
    paintFocusBadge(focusBadge, month.elapsed);
    if (focusByDay.has(selectedFocusDay)) selectFocusDay(selectedFocusDay);
  }

  function open(guest, trigger) {
    selected = guest.id;
    pendingCheer = null;
    cheerSend.disabled = false;
    cheerStatus.hidden = true;
    currentGuest = undefined;
    selectedFocusDay = undefined;
    returnFocus = trigger;
    stamp = listsKey = '';
    showSummary(guest);
    paintFocusBadge(focusBadge, 0);
    paintStreakBadge(streakBadge);
    details.hidden = true;
    status.hidden = false;
    setText(status, '손님 공책을 불러오고 있어요.');
    if (!dialog.open) {
      dialog.showModal();
      name.focus();
    }
    dialog.querySelector('.guest-paper').scrollTop = 0;
  }

  function update(id, guest) {
    if (!dialog.open || id !== selected) return;
    currentGuest = guest;
    if (!guest) {
      socialBadge.hidden = true;
      paintFocusBadge(focusBadge, 0);
      paintStreakBadge(streakBadge);
      report.disabled = true;
      details.hidden = true;
      status.hidden = false;
      setText(status, '이 손님은 카페에서 나갔어요.');
      showActivity('away');
      return;
    }
    showSummary(guest);
    status.hidden = true;
    details.hidden = false;
    if (Number.isFinite(guest.joinedAt)) {
      const joined = new Date(guest.joinedAt);
      const clock = seoulClock(joined);
      const today = clock.dateStamp === seoulClock().dateStamp;
      setText(get('guest-joined-label'), today ? '오늘 접속' : '접속 시각');
      time.dateTime = joined.toISOString();
      time.textContent = (today ? '' : dateLabel.format(joined) + ' ') + formatClock(clock.minutes);
    } else {
      setText(get('guest-joined-label'), '접속 시각');
      time.removeAttribute('datetime');
      time.textContent = '–';
    }
    get('guest-focus').textContent = focusLabel(guest.focusMs, { showSeconds: false });
    setText(coffee, coffeeMenu[guest.drink] ?? '–');
    showFocusHistory(guest.dailyFocus);
    const tasks = guest.tasks ?? {};
    const task = get('guest-current-task');
    if (tasks.current) task.textContent = tasks.current;
    else setText(task, '공개된 지금 할 일이 없어요.');
    const key = JSON.stringify(tasks.lists ?? null);
    if (listsKey !== key) {
      listsKey = key;
      taskLists.hidden = !tasks.lists;
      privateLists.hidden = Boolean(tasks.lists);
      fillList(rowTemplate, get('guest-pending'), get('guest-pending-count'), tasks.lists?.pending, false);
      fillList(rowTemplate, get('guest-completed'), get('guest-completed-count'), tasks.lists?.completed, true);
    }
  }

  cheerForm.addEventListener('submit', async event => {
    event.preventDefault();
    if (!selected || !currentGuest || details.hidden || pendingCheer) return;
    const request = {};
    pendingCheer = request;
    cheerSend.disabled = true;
    cheerStatus.hidden = true;
    try {
      await onCheer({ id: selected, nickname: currentGuest.nickname }, cheerMessage.value);
    } catch (error) {
      if (pendingCheer === request) {
        setText(cheerStatus, error.message);
        cheerStatus.hidden = false;
      }
    } finally {
      if (pendingCheer === request) {
        pendingCheer = null;
        cheerSend.disabled = false;
      }
    }
  });
  report.addEventListener('click', () => {
    if (selected && !report.disabled) onReport(selected, report);
  });
  get('guest-close').addEventListener('click', () => dialog.close());
  dialog.addEventListener('click', event => {
    if (event.target === dialog) dialog.close();
  });
  dialog.addEventListener('close', () => {
    selected = '';
    currentGuest = undefined;
    pendingCheer = null;
    onClose();
    const target = returnFocus?.isConnected && !returnFocus.hidden ? returnFocus : fallbackFocus;
    target.focus({ preventScroll: true });
  });
  function reconnecting() {
    if (!dialog.open) return;
    paintFocusBadge(focusBadge, 0);
    paintStreakBadge(streakBadge);
    report.disabled = true;
    details.hidden = true;
    status.hidden = false;
    setText(status, '연결을 다시 확인하고 있어요.');
    showActivity('reconnecting');
  }

  onLanguageChange(() => {
    if (currentGuest && !details.hidden) update(selected, currentGuest);
  });
  return { open, update, reconnecting };
}
