import { localizedDate, setText, t } from './localization.js';
import { formatClock, seoulClock } from './atmosphere.js';
import { offsetTaskDate, taskDateFromStamp } from './task-store.js';
import { calendarWeekday, daysInMonth, moveMonth } from './calendar.js';

const shortDate = localizedDate({ timeZone: 'UTC', month: 'long', day: 'numeric' });
const fullDate = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric' });
const monthDate = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long' });
const dateValue = date => new Date(date + 'T00:00:00Z');

export function completionDate(stamp) {
  return stamp ? taskDateFromStamp(seoulClock(new Date(stamp)).dateStamp) : '';
}

export function completionTime(stamp) {
  return formatClock(seoulClock(new Date(stamp)).minutes);
}

export function attachTaskHistory({ root, today, makeRow, load, onError }) {
  const get = id => root.querySelector('#' + id);
  const title = get('task-history-month');
  const previous = get('task-history-prev');
  const next = get('task-history-next');
  const calendar = get('task-calendar-days');
  const summary = get('task-history-summary');
  const matchesList = get('task-history-items');
  const empty = get('task-history-empty');
  const older = get('task-older-history');
  const olderSummary = get('task-older-summary');
  const olderItems = get('task-older-items');
  let selected = today;
  let chosenDate = false;
  let completedByDate = new Map();
  let undated = [];
  let remoteCounts = new Map();
  let remoteRows = [];
  let request = 0;

  function makeDay(date, day) {
    const count = (completedByDate.get(date)?.length ?? 0) + (remoteCounts.get(date) ?? 0);
    const chosen = date === selected;
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'task-calendar-day';
    button.dataset.date = date;
    button.textContent = day;
    button.tabIndex = chosen ? 0 : -1;
    button.setAttribute('aria-pressed', String(chosen));
    button.setAttribute('aria-label', t('{date} 완료 {count}개', { date: fullDate.format(dateValue(date)), count }));
    if (date === today) button.setAttribute('aria-current', 'date');
    if (count) {
      const marker = document.createElement('i');
      marker.className = 'task-calendar-mark';
      marker.setAttribute('aria-hidden', 'true');
      button.append(marker);
    }
    return button;
  }

  function render() {
    const month = selected.slice(0, 7);
    title.textContent = monthDate.format(dateValue(selected));
    previous.disabled = !moveMonth(selected, -1);
    next.disabled = !moveMonth(selected, 1);
    const firstWeekday = calendarWeekday(month + '-01');
    const days = Array.from({ length: daysInMonth(month) }, (_, index) => {
      const number = index + 1;
      return makeDay(month + '-' + String(number).padStart(2, '0'), number);
    });
    days[0].style.gridColumnStart = firstWeekday + 1;
    calendar.replaceChildren(...days);

    const completed = [...(completedByDate.get(selected) ?? []), ...remoteRows].sort((a, b) => b.completedAt - a.completedAt);
    summary.textContent = t('{date}에 완료 {count}개', { date: shortDate.format(dateValue(selected)), count: completed.length });
    matchesList.replaceChildren(...completed.map(task => makeRow(task, selected)));
    empty.hidden = completed.length > 0;
    older.hidden = undated.length === 0;
    setText(olderSummary, '완료 날짜 미기록 {count}개', { count: undated.length });
    olderItems.replaceChildren(...undated.map(task => makeRow(task, null)));
  }

  function focusSelected() {
    calendar.querySelector('[aria-pressed="true"]')?.focus({ preventScroll: true });
  }

  async function refresh() {
    const id = ++request;
    try {
      const result = await load(selected);
      if (!result || id !== request) return;
      const focused = calendar.contains(document.activeElement);
      [remoteCounts, remoteRows] = result;
      render();
      if (focused) focusSelected();
    } catch (error) {
      if (id === request) onError(error.message);
    }
  }

  function choose(date, focus = false) {
    if (date && date !== selected) {
      chosenDate = true;
      if (selected.slice(0, 7) !== date.slice(0, 7)) remoteCounts = new Map();
      remoteRows = [];
      selected = date;
      render();
      refresh();
    }
    if (focus) focusSelected();
  }

  previous.addEventListener('click', () => choose(moveMonth(selected, -1)));
  next.addEventListener('click', () => choose(moveMonth(selected, 1)));
  calendar.addEventListener('click', event => {
    const date = event.target.closest('button[data-date]')?.dataset.date;
    if (date) choose(date, true);
  });
  calendar.addEventListener('keydown', event => {
    const daily = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 };
    let date;
    if (Object.hasOwn(daily, event.key)) date = offsetTaskDate(selected, daily[event.key]);
    else if (event.key === 'PageUp') date = moveMonth(selected, -1);
    else if (event.key === 'PageDown') date = moveMonth(selected, 1);
    else return;
    event.preventDefault();
    event.stopPropagation();
    choose(date, true);
  });

  return {
    focusSelected, refresh,
    find: id => remoteRows.find(task => task.id === id),
    show(tasks, currentDay) {
      if (!chosenDate && currentDay !== today) {
        selected = currentDay;
        remoteRows = [];
        refresh();
      }
      today = currentDay;
      completedByDate = new Map();
      undated = [];
      for (const task of tasks) {
        if (!task.done || task.server) continue;
        const date = completionDate(task.completedAt);
        if (date) {
          if (!completedByDate.has(date)) completedByDate.set(date, []);
          completedByDate.get(date).push(task);
        } else {
          undated.push(task);
        }
      }
      for (const entries of completedByDate.values()) entries.sort((a, b) => b.completedAt - a.completedAt);
      render();
    }
  };
}
