import { addDays, analysisDayCount, dateKey, dayStart, maxAnalysisDays } from './analytics.js';
import { calendarWeekday, daysInMonth, moveMonth } from '../calendar.js';

import { localizedDate } from '../localization.js';
import { adminText } from './localization.js';

const fullDate = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long', day: 'numeric' });
const monthDate = localizedDate({ timeZone: 'UTC', year: 'numeric', month: 'long' });
const asDate = date => new Date(date + 'T00:00:00Z');
const firstDate = '0001-01-01';
const dayOffsets = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 };

export function attachAnalysisDatePicker(root, filters, applyFilters) {
  const popup = root.querySelector('#analysis-calendar');
  const title = root.querySelector('#analysis-calendar-title');
  const grid = root.querySelector('.analysis-calendar-days');
  const previous = root.querySelector('[data-calendar-month="-1"]');
  const next = root.querySelector('[data-calendar-month="1"]');
  const selection = root.querySelector('.analysis-calendar-selection');
  const limit = root.querySelector('.analysis-calendar-limit');
  const applyButton = root.querySelector('[data-calendar-apply]');
  const modes = [...root.querySelectorAll('[data-date-mode]')];
  let opener = null;
  let today;
  let focusedDate;
  let draft;

  function syncModes() {
    for (const button of modes) {
      button.setAttribute('aria-pressed', String(button.dataset.dateMode === filters.mode));
      if (button.hasAttribute('aria-expanded')) button.setAttribute('aria-expanded', String(button === opener));
    }
  }

  function rangeState(date) {
    if (draft.mode === 'date') return date === draft.date ? 'single' : '';
    if (date === draft.from) return draft.to && draft.from !== draft.to ? 'start' : 'single';
    if (date === draft.to) return 'end';
    return draft.to && date > draft.from && date < draft.to ? 'inside' : '';
  }

  function allowedDates() {
    if (draft.mode !== 'range' || draft.to) return [firstDate, today];
    const earliest = addDays(draft.from, 1 - maxAnalysisDays);
    const latest = addDays(draft.from, maxAnalysisDays - 1);
    return [earliest < firstDate ? firstDate : earliest, latest > today ? today : latest];
  }

  function makeDay(month, day, earliest, latest) {
    const date = month + '-' + String(day).padStart(2, '0');
    const button = document.createElement('button');
    const range = rangeState(date);
    button.type = 'button';
    button.className = 'pixel-button analysis-calendar-day';
    button.textContent = day;
    button.dataset.calendarDate = date;
    button.tabIndex = date === focusedDate ? 0 : -1;
    button.disabled = date < earliest || date > latest;
    if (range) button.dataset.range = range;
    button.setAttribute('aria-label', fullDate.format(asDate(date)));
    button.setAttribute('aria-pressed', String(Boolean(range)));
    if (date === today) button.setAttribute('aria-current', 'date');
    return button;
  }

  function render() {
    const month = focusedDate.slice(0, 7);
    const [earliest, latest] = allowedDates();
    title.textContent = monthDate.format(asDate(month + '-01'));
    previous.disabled = month === earliest.slice(0, 7);
    next.disabled = month === latest.slice(0, 7);
    const days = Array.from({ length: daysInMonth(month) }, (_, i) => makeDay(month, i + 1, earliest, latest));
    days[0].style.gridColumnStart = calendarWeekday(month + '-01') + 1;
    grid.replaceChildren(...days);
    const isRange = draft.mode === 'range';
    limit.hidden = !isRange;
    if (!isRange) selection.textContent = draft.date;
    else selection.textContent = draft.to
      ? `${draft.from} ~ ${draft.to} · ${adminText('{count}일', { count: analysisDayCount(draft.from, draft.to) })}`
      : adminText('{date}부터 · 종료일 선택', { date: draft.from });
    applyButton.disabled = isRange && !draft.to;
  }

  function focusDay() {
    grid.querySelector('button[tabindex="0"]')?.focus({ preventScroll: true });
  }

  function close(restoreFocus = false) {
    const trigger = opener;
    opener = null;
    popup.hidden = true;
    syncModes();
    if (restoreFocus) trigger?.focus({ preventScroll: true });
  }

  function open(trigger) {
    if (trigger === opener) {
      close(true);
      return;
    }
    today = dateKey();
    const available = date => Number.isFinite(dayStart(date)) && date >= firstDate && date <= today ? date : today;
    const mode = trigger.dataset.dateMode;
    if (mode === 'date') {
      draft = { mode, date: available(filters.date) };
      focusedDate = draft.date;
    } else {
      const savedFrom = available(filters.from);
      const savedTo = available(filters.to);
      const to = savedTo < savedFrom ? savedFrom : savedTo;
      const earliest = addDays(to, 1 - maxAnalysisDays);
      draft = { mode, from: savedFrom < earliest ? earliest : savedFrom, to };
      focusedDate = draft.to;
    }
    opener = trigger;
    syncModes();
    render();
    popup.hidden = false;
    focusDay();
  }

  function goTo(date, focus = true) {
    if (!date) return;
    const [earliest, latest] = allowedDates();
    focusedDate = date < earliest ? earliest : date > latest ? latest : date;
    render();
    if (focus) focusDay();
  }

  function choose(date) {
    if (draft.mode === 'date') draft.date = date;
    else if (draft.to) {
      draft.from = date;
      draft.to = '';
    } else if (date < draft.from) {
      draft.to = draft.from;
      draft.from = date;
    } else draft.to = date;
    goTo(date);
  }

  function apply(values, trigger) {
    applyFilters(values);
    close();
    trigger.focus({ preventScroll: true });
  }

  root.addEventListener('click', event => {
    const button = event.target.closest('button');
    if (!button || button.disabled) return;
    if (button.dataset.dateMode === 'today') apply({ mode: 'today' }, button);
    else if (button.dataset.dateMode) open(button);
    else if (!opener) return;
    else if (button.hasAttribute('data-calendar-apply')) apply(draft, opener);
    else if (button.dataset.calendarDate) choose(button.dataset.calendarDate);
    else if (button.dataset.calendarMonth) {
      goTo(moveMonth(focusedDate, Number(button.dataset.calendarMonth)), false);
      if (button.disabled) focusDay();
    }
  });

  root.addEventListener('keydown', event => {
    if (!opener) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      close(true);
      return;
    }
    const date = event.target.closest('[data-calendar-date]')?.dataset.calendarDate;
    if (!date || event.altKey || event.ctrlKey || event.metaKey) return;
    const key = event.key;
    if (Object.hasOwn(dayOffsets, key)) goTo(addDays(date, dayOffsets[key]));
    else if (key === 'Home' || key === 'End') goTo(addDays(date, (key === 'Home' ? 0 : 6) - calendarWeekday(date)));
    else if (key === 'PageUp' || key === 'PageDown') goTo(moveMonth(date, key === 'PageUp' ? -1 : 1));
    else return;
    event.preventDefault();
  });

  function dismiss(event) {
    if (opener && !root.contains(event.target)) close();
  }
  root.addEventListener('focusout', event => {
    if (opener && event.relatedTarget && !root.contains(event.relatedTarget)) close();
  });
  document.addEventListener('pointerdown', dismiss);
  syncModes();
  return () => document.removeEventListener('pointerdown', dismiss);
}
