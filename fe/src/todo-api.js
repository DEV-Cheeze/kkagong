import { api } from './api.js';
import { guestSettings } from './guest-api.js';
import { applyTaskOrder } from './task-store.js';
import { createUuid } from './uuid.js';

const path = '/todos';
const times = ({ title, start, end }) => ({ title, referenceStartTime: start || null, referenceEndTime: end || null });

function task({ todoId, title, referenceStartTime, referenceEndTime, completedAt }, date) {
  return {
    id: String(todoId), title, date, start: referenceStartTime?.slice(0, 5) ?? '', end: referenceEndTime?.slice(0, 5) ?? '',
    done: Boolean(completedAt), completedAt: completedAt ? Date.parse(completedAt) : null, server: true
  };
}

export function createTodoApi() {
  const lists = new Map();
  const planned = new Map();
  let selected;
  let revision = 0;
  let createAttempt;
  let sharing = { shareCurrentTask: false, shareTodayTasks: false };

  return {
    get current() { return selected; },
    get sharing() { return sharing; },
    setSharing(settings) {
      sharing = { shareCurrentTask: settings.shareCurrentTask, shareTodayTasks: settings.shareTodayTasks };
    },
    tasks(dates) {
      const entries = [...new Set(dates)].flatMap(date => lists.get(date) ?? []);
      return selected ? [...entries.filter(item => item.id !== selected.id), selected] : entries;
    },
    async load(dates) {
      const version = ++revision;
      const results = await Promise.all([...new Set(dates)].map(date => api(path, { query: { date } })));
      if (version !== revision) return;
      for (const { date, todos } of results) {
        const entries = todos.map(item => task(item, date));
        lists.set(date, entries);
        for (const item of entries) planned.set(item.id, date);
      }
      const current = results[0]?.currentTodo;
      selected = current ? task(current, planned.get(String(current.todoId)) ?? '') : null;
    },
    async share(patch) { sharing = await guestSettings('display-settings', patch); },
    async reorder(plannedDate, ids) {
      await api(path + '/order', { method: 'PATCH', body: { plannedDate, todoIds: ids.map(Number) } });
      // Keep the accepted order available if the following list refresh fails.
      revision++;
      const entries = lists.get(plannedDate) ?? [];
      const byId = new Map(entries.map(item => [item.id, item]));
      if (ids.every(id => byId.has(id))) lists.set(plannedDate, applyTaskOrder(entries, ids.map(id => byId.get(id))));
    },
    async select(item) {
      const previous = selected;
      // Local selection always resets visibility. Hide the previous title before replacing it.
      if (sharing.shareCurrentTask) await this.share({ shareCurrentTask: false });
      await api(path + '/current', { method: item ? 'PUT' : 'DELETE', body: item ? { todoId: Number(item.id) } : undefined });
      selected = item;
      if (item?.date) planned.set(item.id, item.date);
      // Keep the old planned row while the next list is loading.
      if (previous?.date && !lists.get(previous.date)?.some(row => row.id === previous.id)) {
        lists.set(previous.date, [...(lists.get(previous.date) ?? []), previous]);
      }
    },
    async save(changes, item) {
      const body = { ...times(changes), plannedDate: changes.date };
      if (!item) {
        const key = JSON.stringify(body);
        if (createAttempt?.key !== key) createAttempt = { key, id: createUuid() };
        const { todoId } = await api(path, { method: 'POST', body: { ...body, createRequestId: createAttempt.id } });
        planned.set(String(todoId), changes.date);
        const entries = lists.get(changes.date) ?? [];
        lists.set(changes.date, [...entries.filter(row => row.id !== String(todoId)), task({ ...body, todoId }, changes.date)]);
        createAttempt = null;
        return;
      }
      if (item.date !== changes.date) {
        await api(`${path}/${item.id}/planned-date`, { method: 'PATCH', body: { plannedDate: changes.date } });
        planned.set(item.id, changes.date);
      }
      const data = await api(`${path}/${item.id}`, { method: 'PATCH', body: times(changes) });
      const updated = task(data, changes.date);
      if (selected?.id === item.id) selected = updated;
      for (const [date, entries] of lists) lists.set(date, entries.filter(row => row.id !== item.id));
      lists.set(changes.date, [...(lists.get(changes.date) ?? []), updated]);
    },
    async complete(item, done) {
      const data = await api(`${path}/${item.id}/completion`, { method: done ? 'PUT' : 'DELETE' });
      const date = planned.get(item.id) ?? item.date;
      const updated = task(data, date);
      if (selected?.id === item.id) selected = null;
      if (date) {
        const entries = lists.get(date) ?? [];
        lists.set(date, [...entries.filter(row => row.id !== item.id), updated]);
      }
    },
    async remove(item) {
      await api(`${path}/${item.id}`, { method: 'DELETE' });
      if (selected?.id === item.id) selected = null;
      for (const [date, entries] of lists) lists.set(date, entries.filter(row => row.id !== item.id));
    },
    async completionMonth(month) {
      const data = await api(path + '/completion-records/calendar', { query: { month } });
      return new Map(data.days.map(day => [day.date, day.completedCount]));
    },
    async completions(date) {
      const data = await api(path + '/completion-records', { query: { date } });
      return data.records.map(item => task(item, planned.get(String(item.todoId)) ?? ''));
    }
  };
}
