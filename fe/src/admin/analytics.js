import { getLanguage } from '../localization.js';
import { adminText } from './localization.js';
import { calendarWeekday } from '../calendar.js';

export const dayMs = 86_400_000;
export const minuteMs = 60_000;
export const maxAnalysisDays = 30;
const koreaOffset = 9 * 60 * minuteMs;

export function dateKey(time = Date.now()) {
  return new Date(time + koreaOffset).toISOString().slice(0, 10);
}

export function dayStart(date) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) return NaN;
  const time = Date.parse(date + 'T00:00:00+09:00');
  return Number.isFinite(time) && dateKey(time) === date ? time : NaN;
}

export function addDays(date, count) {
  return dateKey(dayStart(date) + count * dayMs);
}

export function analysisDayCount(from, to) {
  return (dayStart(to) - dayStart(from)) / dayMs + 1;
}

export function kstDateTime(value) {
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(value)) return NaN;
  if (!Number.isFinite(dayStart(value.slice(0, 10)))) return NaN;
  const time = Date.parse(value + '+09:00');
  return Number.isFinite(time) && dateTimeInput(time) === value ? time : NaN;
}

export function dateTimeInput(time) {
  return new Date(time + koreaOffset).toISOString().slice(0, 16);
}

export function dateTimeLabel(time) {
  return time ? dateTimeInput(time).replace('T', ' ') : '—';
}

export function durationParts(time) {
  const seconds = Math.floor(time / 1000);
  if (!seconds) return [[0, '']];
  const hour = Math.floor(seconds / 3600);
  const minute = Math.floor(seconds / 60) % 60;
  if (hour) return [[hour, '시간'], [minute, '분']];
  return minute ? [[minute, '분'], [seconds % 60, '초']] : [[seconds, '초']];
}

export function durationLabel(time) {
  const separator = getLanguage() === 'en' ? ' ' : '';
  return durationParts(time).map(([value, unit]) => unit ? value + separator + adminText(unit) : String(value)).join(' ');
}

function groupIntervals(entries, from, to) {
  const groups = new Map();
  for (const { id, start, end } of entries) {
    const a = Math.max(from, start);
    const b = Math.min(to, end);
    if (a >= b) continue;
    if (!groups.has(id)) groups.set(id, []);
    groups.get(id).push([a, b]);
  }
  for (const [id, intervals] of groups) {
    const merged = [];
    for (const interval of intervals.sort((a, b) => a[0] - b[0])) {
      const previous = merged.at(-1);
      if (previous && interval[0] <= previous[1]) previous[1] = Math.max(previous[1], interval[1]);
      else merged.push(interval);
    }
    groups.set(id, merged);
  }
  return groups;
}

function peak(intervals) {
  const changes = new Map();
  for (const [start, end] of intervals) {
    if (start >= end) continue;
    changes.set(start, (changes.get(start) ?? 0) + 1);
    changes.set(end, (changes.get(end) ?? 0) - 1);
  }
  let value = 0;
  let at = null;
  let count = 0;
  for (const time of [...changes.keys()].sort((a, b) => a - b)) {
    count += changes.get(time);
    if (count > value) {
      value = count;
      at = time;
    }
  }
  return { value, at };
}

export function dailyFacts(date, ledger, activity, now) {
  const from = dayStart(date);
  const end = Math.min(from + dayMs, now + 1);
  const visits = groupIntervals(activity.visits, from, end);
  const focusing = groupIntervals(activity.focus, from, end);
  const rooms = groupIntervals(activity.rooms, from, end);
  const qualifiedOnline = [];
  const focusByGuest = {};
  let duration = 0;
  let qualified = 0;
  for (const [id, intervals] of focusing) {
    let elapsed = 0;
    let qualifiedAt = null;
    for (const [a, b] of intervals) {
      if (qualifiedAt === null && elapsed + b - a >= 10 * minuteMs) qualifiedAt = a + 10 * minuteMs - elapsed;
      elapsed += b - a;
    }
    duration += elapsed;
    focusByGuest[id] = elapsed;
    if (qualifiedAt === null) continue;
    qualified++;
    for (const [a, b] of visits.get(id) ?? []) qualifiedOnline.push([Math.max(a, qualifiedAt), b]);
  }
  const row = {
    date, qualified, duration, focusCount: focusing.size,
    returning: ledger.filter(guest => guest.first < from && visits.has(guest.id)).length,
    rooms: peak([...rooms.values()].flat()),
    concurrent: peak(qualifiedOnline),
    issued: ledger.filter(guest => guest.issued >= from && guest.issued < end).length,
    cumulative: ledger.filter(guest => guest.issued < end).length
  };
  return { row, focusByGuest };
}

export function datesFor(filters, today) {
  const from = filters.mode === 'today' ? today : filters.mode === 'date' ? filters.date : filters.from;
  const to = filters.mode === 'range' ? filters.to : from;
  if (!Number.isFinite(dayStart(from)) || !Number.isFinite(dayStart(to))) throw new Error('조회 날짜를 모두 선택해 주세요.');
  if (from > to) throw new Error('시작일을 종료일과 같거나 이전으로 선택해 주세요.');
  if (to > today) throw new Error('오늘까지 조회할 수 있어요.');
  if (analysisDayCount(from, to) > maxAnalysisDays) throw new Error(adminText('최대 {count}일까지 조회할 수 있어요.', { count: maxAnalysisDays }));
  return { from, to };
}

function rowsFor(db, from, to, today, now) {
  const rows = [];
  for (let date = from; date <= to; date = addDays(date, 1)) {
    if (date < db.collectedSince) {
      rows.push({ date, status: 'uncollected' });
      continue;
    }
    const fact = db.facts[date] ?? dailyFacts(date, db.ledger, { visits: [], focus: [], rooms: [] }, now).row;
    rows.push({ ...fact, status: date === today ? 'collecting' : 'collected' });
  }
  return rows;
}

function summarize(rows) {
  if (rows.length === 0) return null;
  const sum = field => rows.reduce((total, row) => total + row[field], 0);
  const max = field => rows.reduce((best, row) =>
    row[field].value > best.value ? row[field] : best, { value: 0, at: null });
  return {
    qualified: sum('qualified') / rows.length,
    average: sum('duration') / Math.max(1, sum('focusCount')),
    returning: sum('returning') / rows.length,
    rooms: max('rooms'),
    concurrent: max('concurrent'),
    issued: sum('issued'),
    cumulative: rows.at(-1).cumulative
  };
}

export function analysisBuckets(rows, interval) {
  const buckets = new Map();
  for (const row of rows) {
    let key = row.date;
    if (interval === 'week') key = addDays(row.date, -((calendarWeekday(row.date) + 6) % 7));
    else if (interval === 'month') key = row.date.slice(0, 7);
    if (!buckets.has(key)) buckets.set(key, []);
    buckets.get(key).push(row);
  }
  return Array.from(buckets.values(), days => {
    const collected = days.filter(day => day.status !== 'uncollected');
    return {
      from: days[0].date, to: days.at(-1).date,
      count: collected.length, days: days.length, summary: summarize(collected)
    };
  });
}

export function analysisFor(db, filters, now) {
  const today = dateKey(now);
  const { from, to } = datesFor(filters, today);
  const rows = rowsFor(db, from, to, today, now);
  const collected = rows.filter(row => row.status !== 'uncollected');
  const previousStart = dayStart(from) - rows.length * dayMs;
  let comparison = null;
  if (previousStart >= dayStart(db.collectedSince)) {
    const previousFrom = dateKey(previousStart);
    const previousTo = addDays(from, -1);
    comparison = {
      from: previousFrom,
      to: previousTo,
      summary: summarize(rowsFor(db, previousFrom, previousTo, today, now))
    };
  }
  return { rows, count: collected.length, from, to, today, summary: summarize(collected), comparison };
}
