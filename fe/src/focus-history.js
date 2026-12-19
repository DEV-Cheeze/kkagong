const defaultPrefix = 'sweetsants-focus-segment-v1:';
const dayLength = 86_400_000;
const seoulOffset = 9 * 3_600_000;

export function focusDay(timestamp = Date.now()) {
  return Math.floor((timestamp + seoulOffset) / dayLength);
}

function midnight(day) {
  return day * dayLength - seoulOffset;
}

function valid(segment) {
  return Number.isSafeInteger(segment?.start) && Number.isSafeInteger(segment?.end) &&
    segment.start >= 0 && segment.end > segment.start && segment.end <= 8.64e15;
}

function readSegment(prefix, key, value) {
  try {
    const segment = JSON.parse(value);
    return valid(segment) && key === prefix + segment.start ? segment : null;
  } catch {
    return null;
  }
}

export function createFocusHistory(prefix = defaultPrefix) {
  const recorded = new Map();
  let loaded = false;

  function restore() {
    if (loaded) return;
    loaded = true;
    try {
      for (let i = 0; i < localStorage.length; i++) {
        const key = localStorage.key(i);
        if (!key?.startsWith(prefix)) continue;
        const segment = readSegment(prefix, key, localStorage.getItem(key));
        if (segment) recorded.set(segment.start, segment);
      }
    } catch {
      // Session totals remain available in memory when storage is disabled.
    }
  }

  function record(segment, completed) {
    if (!valid(segment)) return;
    restore();
    const key = prefix + segment.start;
    const saved = { ...segment, completed };
    try {
      const existing = readSegment(prefix, key, localStorage.getItem(key));
      if (existing) {
        recorded.set(existing.start, existing);
        return;
      }
      localStorage.setItem(key, JSON.stringify(saved));
    } catch {
      // Preserve the current visit's records even if storage is full.
    }
    if (!recorded.has(saved.start)) recorded.set(saved.start, saved);
  }

  window.addEventListener('storage', event => {
    if (event.key === null) {
      recorded.clear();
      loaded = false;
      return;
    }
    if (!event.key.startsWith(prefix)) return;
    const segment = readSegment(prefix, event.key, event.newValue);
    if (segment) recorded.set(segment.start, segment);
    else recorded.delete(Number(event.key.slice(prefix.length)));
  });

  function intervals(active) {
    restore();
    const all = [...recorded.values()];
    if (valid(active) && !recorded.has(active.start)) all.push(active);
    return all;
  }

  function elapsedSince(start, now, active) {
    const relevant = intervals(active).filter(segment => segment.end > start && segment.start < now)
      .sort((a, b) => a.start - b.start);
    let covered = start;
    let elapsed = 0;
    for (const segment of relevant) {
      const begins = Math.max(covered, segment.start);
      const end = Math.min(now, segment.end);
      if (end <= begins) continue;
      elapsed += end - begins;
      covered = end;
    }
    return elapsed;
  }

  function days(first, count, active) {
    const all = intervals(active);
    const oldest = all.reduce((day, segment) => Math.min(day, focusDay(segment.start)), Infinity);
    const relevant = all.filter(segment => segment.start < midnight(first + count) && segment.end >= midnight(first))
      .sort((a, b) => a.start - b.start);
    const rows = Array.from({ length: count }, (_, index) => {
      const day = first + index;
      const startOfDay = midnight(day);
      const endOfDay = midnight(day + 1);
      let covered = startOfDay;
      let elapsed = 0;
      let completed = 0;
      for (const segment of relevant) {
        const start = Math.max(covered, segment.start);
        const end = Math.min(endOfDay, segment.end);
        if (end > start) {
          elapsed += end - start;
          covered = end;
        }
        if (segment.completed === true && focusDay(segment.end) === day) completed++;
      }
      return { day, elapsed, completed };
    });
    return { rows, oldest };
  }

  return { record, days, elapsedSince };
}
