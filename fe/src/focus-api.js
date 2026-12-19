import { api } from './api.js';
import { focusDay } from './focus-history.js';
import { taskDateFromStamp } from './task-store.js';

export function createFocusStats(isGuest, onError) {
  const days = new Map();
  const requests = new Map();
  let summary;

  function request(key, ttl, read) {
    if ((requests.get(key) ?? 0) > Date.now()) return;
    requests.set(key, Infinity);
    read().then(() => {
      requests.set(key, Date.now() + ttl);
    }).catch(error => {
      requests.set(key, Date.now() + 15_000);
      onError(error.message);
    });
  }

  return {
    summary() {
      if (isGuest()) {
        request('summary', 15_000, async () => {
          const data = await api('/guests/me/focus-summary');
          summary = { ...data, receivedAt: Date.now() };
        });
      }
      return summary;
    },
    history(first, count, local) {
      const today = focusDay();
      const last = Math.min(first + count - 1, today);
      const from = taskDateFromStamp(first);
      const to = taskDateFromStamp(last);
      if (isGuest() && from && to && first <= last) {
        request(from + '/' + to, last === today ? 15_000 : 120_000, async () => {
          const data = await api('/guests/me/focus-history', { query: { from, to } });
          days.set(first - 1, data.previousDayFocusMs);
          for (const item of data.dailyFocus) days.set(Date.parse(item.date) / 86_400_000, item.focusMs);
        });
      }
      return {
        oldest: isGuest() ? Math.min(0, local.oldest) : local.oldest,
        rows: local.rows.map(row => ({ ...row, elapsed: row.elapsed + (days.get(row.day) ?? 0) }))
      };
    }
  };
}
