import { localizedDate, onLanguageChange, t } from './localization.js';
import { calendarWeekday, daysInMonth, moveMonth } from './calendar.js';
import { focusDay } from './focus-history.js';
import { taskDateFromStamp } from './task-store.js';

const oldestYear = 1970;
const heatmapThresholds = [1000, 15 * 60_000, 45 * 60_000, 120 * 60_000];
const dateFormatter = localizedDate({
  timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric'
});

const shortMonth = localizedDate({ timeZone: 'UTC', month: 'short' });
const fullMonth = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long' });

export function focusLabel(milliseconds, { showSeconds = true } = {}) {
  const seconds = Math.floor(Math.max(0, milliseconds) / 1000);
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  const parts = [];
  if (hours) parts.push(t('{value}시간', { value: hours }));
  parts.push(t('{value}분', { value: minutes }));
  if (showSeconds) parts.push(t('{value}초', { value: seconds % 60 }));
  return parts.join(' ');
}

export function focusDateLabel(day) {
  return dateFormatter.format(new Date(taskDateFromStamp(day) + 'T00:00:00Z'));
}

export function focusMonth(day, getFocus, now) {
  const month = taskDateFromStamp(day).slice(0, 7);
  const firstDate = month + '-01';
  const first = focusDay(Date.parse(firstDate + 'T00:00:00Z'));
  const { rows } = getFocus(first, daysInMonth(month), now);
  const today = focusDay(now);
  const elapsed = rows.reduce((sum, row) => row.day <= today ? sum + row.elapsed : sum, 0);
  return { month, first, weekday: calendarWeekday(firstDate), rows, elapsed };
}

function createMonthCells(grid, { weekday, rows }, onSelect, calendar) {
  const blanks = Array.from({ length: weekday }, () => {
    const blank = document.createElement('span');
    blank.setAttribute('aria-hidden', 'true');
    return blank;
  });
  const cells = rows.map(({ day }, index) => {
    const button = document.createElement('button');
    button.type = 'button';
    button.dataset.focusDay = day;
    button.addEventListener('click', () => onSelect(day));
    button.className = calendar ? 'task-calendar-day' : 'profile-heatmap-cell';
    if (calendar) {
      const mark = document.createElement('i');
      mark.className = 'task-calendar-mark';
      mark.setAttribute('aria-hidden', 'true');
      button.append(String(index + 1), mark);
    }
    return button;
  });
  grid.replaceChildren(...blanks, ...cells);
  return cells;
}

function enableDayNavigation(grid, horizontal, vertical) {
  grid.addEventListener('keydown', event => {
    const step = { ArrowLeft: -horizontal, ArrowRight: horizontal, ArrowUp: -vertical, ArrowDown: vertical }[event.key];
    if (!step || !event.target.matches('button')) return;
    event.preventDefault();
    const next = Number(event.target.dataset.focusDay) + step;
    grid.querySelector('[data-focus-day="' + next + '"]:not(:disabled)')?.focus();
  });
  grid.addEventListener('focusin', event => {
    if (!event.target.matches('button')) return;
    const previous = grid.querySelector('[tabindex="0"]');
    if (previous) previous.tabIndex = -1;
    event.target.tabIndex = 0;
  });
}

function setTabStop(grid, day) {
  if (grid.contains(document.activeElement)) return;
  for (const cell of grid.querySelectorAll('button')) {
    cell.tabIndex = Number(cell.dataset.focusDay) === day ? 0 : -1;
  }
}

function paintDay(button, row, today, heatmap = false) {
  const current = row.day === today;
  const future = row.day > today;
  const date = focusDateLabel(row.day);
  const detail = future ? t('예정') : t('집중 {duration}', { duration: focusLabel(row.elapsed) });
  const label = date + ' ' + detail;
  button.disabled = future;
  button.setAttribute('aria-label', label);
  if (heatmap) button.dataset.tooltip = date + '\n' + detail;
  else button.title = label;
  if (current) button.setAttribute('aria-current', 'date');
  else button.removeAttribute('aria-current');
}

export function attachFocusHeatmap(grid, label, onSelect) {
  enableDayNavigation(grid, 7, 1);
  let month = '';
  let cells = [];
  return (data, today) => {
    if (data.month !== month) {
      month = data.month;
      cells = createMonthCells(grid, data, onSelect, false);
    }
    const date = new Date(month + '-01T00:00:00Z');
    label.textContent = shortMonth.format(date);
    grid.setAttribute('aria-label', t('{date} 날짜별 집중 시간', { date: fullMonth.format(date) }));
    data.rows.forEach((row, index) => {
      const button = cells[index];
      paintDay(button, row, today, true);
      button.dataset.level = heatmapThresholds.filter(threshold => row.elapsed >= threshold).length;
    });
    setTabStop(grid, Math.min(today, data.first + cells.length - 1));
  };
}

export function attachFocusCalendar(root, { getFocus, onSelect }) {
  const grid = root.querySelector('#focus-calendar-days');
  const year = root.querySelector('#focus-calendar-year');
  const month = root.querySelector('#focus-calendar-month');
  const previous = root.querySelector('#focus-month-prev');
  const next = root.querySelector('#focus-month-next');
  let requestedDay;
  let selectedDay;
  let displayedMonth = '';
  let lastYear;
  let cells = [];

  enableDayNavigation(grid, 1, 7);
  function monthNames() {
    const selected = month.value;
    month.replaceChildren(...Array.from({ length: 12 }, (_, index) => {
      const value = String(index + 1).padStart(2, '0');
      return new Option(shortMonth.format(new Date('2000-' + value + '-01T00:00:00Z')), value);
    }));
    month.value = selected;
    lastYear = undefined;
  }
  monthNames();
  onLanguageChange(monthNames);

  function selectMonth(value) {
    const now = Date.now();
    const today = focusDay(now);
    const currentMonth = taskDateFromStamp(today).slice(0, 7);
    const target = value > currentMonth ? currentMonth : value;
    requestedDay = focusDay(Date.parse(target + '-01T00:00:00Z'));
    render(today, now, selectedDay);
  }

  function render(today, now, selected) {
    selectedDay = selected;
    const data = focusMonth(requestedDay, getFocus, now);
    const currentMonth = taskDateFromStamp(today).slice(0, 7);
    const currentYear = Number(currentMonth.slice(0, 4));
    if (currentYear !== lastYear) {
      lastYear = currentYear;
      year.replaceChildren(...Array.from({ length: currentYear - oldestYear + 1 }, (_, index) => {
        const value = currentYear - index;
        return new Option(t('{year}년', { year: value }), String(value));
      }));
    }
    if (data.month !== displayedMonth) {
      displayedMonth = data.month;
      cells = createMonthCells(grid, data, onSelect, true);
    }
    [year.value, month.value] = displayedMonth.split('-');
    for (const option of month.options) option.disabled = year.value + '-' + option.value > currentMonth;
    previous.disabled = displayedMonth <= oldestYear + '-01';
    next.disabled = displayedMonth >= currentMonth;
    data.rows.forEach((row, index) => {
      const button = cells[index];
      paintDay(button, row, today);
      button.setAttribute('aria-pressed', String(row.day === selected));
      button.lastElementChild.hidden = row.elapsed < 1000;
    });
    const inMonth = selected >= data.first && selected < data.first + cells.length;
    setTabStop(grid, inMonth ? selected : data.first);
  }

  previous.addEventListener('click', () => selectMonth(moveMonth(displayedMonth + '-01', -1).slice(0, 7)));
  next.addEventListener('click', () => selectMonth(moveMonth(displayedMonth + '-01', 1).slice(0, 7)));
  year.addEventListener('change', () => selectMonth(year.value + '-' + month.value));
  month.addEventListener('change', () => selectMonth(year.value + '-' + month.value));

  return {
    openAt(day) { requestedDay = day; },
    render,
    focusDate() {
      (grid.querySelector('[aria-pressed="true"]') ?? grid.querySelector('button:not(:disabled)'))?.focus();
    }
  };
}
