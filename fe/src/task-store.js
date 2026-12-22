export const taskNotebookKey = 'sweetsants-task-notebook-v2';

const oldPrefix = 'sweetsants-tasks-v1:';
const dayLength = 86_400_000;
const minDate = '0001-01-01';
const maxDate = '9999-12-31';
const latestCompletion = Date.parse(maxDate + 'T23:59:59.999+09:00');

export function taskDateFromStamp(stamp) {
  const date = new Date(stamp * dayLength);
  if (!Number.isFinite(date.getTime())) return '';
  const value = date.toISOString().slice(0, 10);
  return value >= minDate && value <= maxDate && /^\d{4}-\d{2}-\d{2}$/.test(value) ? value : '';
}

export function offsetTaskDate(value, days) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return '';
  const time = Date.parse(value + 'T00:00:00Z');
  const stamp = time / dayLength;
  if (taskDateFromStamp(stamp) !== value) return '';
  return taskDateFromStamp(stamp + days);
}

function parseSaved(text) {
  try { return JSON.parse(text); } catch { return null; }
}

function timeOrEmpty(value) {
  return typeof value === 'string' && /^(?:[01]\d|2[0-3]):[0-5]\d$/.test(value) ? value : '';
}

export function applyTaskOrder(tasks, ordered) {
  const ids = new Set(ordered.map(task => task.id));
  let index = 0;
  return tasks.map(task => ids.has(task.id) ? ordered[index++] : task);
}

export function mergeTaskOrder(tasks, dates, activeId) {
  for (const date of new Set(dates)) {
    const pending = tasks.filter(task => task.date === date && !task.done && task.id !== activeId);
    const server = pending.filter(task => task.server);
    const local = pending.filter(task => !task.server);
    if (!server.length || !local.length) continue;

    // Restore the local rows around the latest server order without changing that order.
    const slots = Array.from({ length: server.length + 1 }, () => []);
    for (const task of local) slots[Math.min(task.serverTasksBefore ?? 0, server.length)].push(task);
    const ordered = [...slots[0]];
    for (const [index, task] of server.entries()) ordered.push(task, ...slots[index + 1]);
    tasks = applyTaskOrder(tasks, ordered);
  }
  return tasks;
}

function readTask(value, fallbackDate) {
  const date = offsetTaskDate(value?.date, 0) || fallbackDate;
  const title = typeof value?.title === 'string' ? value.title : value?.text;
  if (!date || !value?.id || typeof value.id !== 'string' || typeof title !== 'string' || !title.trim()) return null;
  const done = value.done === true;
  const stamp = value.completedAt;
  const completedAt = done && Number.isSafeInteger(stamp) && stamp > 0 && stamp <= latestCompletion ? stamp : null;
  const before = value.serverTasksBefore;
  const serverTasksBefore = Number.isSafeInteger(before) && before > 0 ? before : undefined;
  return { id: value.id, title, date, start: timeOrEmpty(value.start), end: timeOrEmpty(value.end), done, completedAt, serverTasksBefore };
}

function migrateTasks(today) {
  const tasks = [];
  let activeId = '';
  for (let index = 0; index < localStorage.length; index++) {
    const key = localStorage.key(index);
    if (!key?.startsWith(oldPrefix)) continue;
    const stamp = Number(key.slice(oldPrefix.length));
    const date = Number.isInteger(stamp) ? taskDateFromStamp(stamp) : '';
    if (!date) continue;
    const old = parseSaved(localStorage.getItem(key));
    if (!Array.isArray(old?.tasks)) continue;
    const entries = old.tasks.map(task => readTask(task, date)).filter(Boolean);
    tasks.push(...entries);
    if (date === today && entries.some(task => task.id === old.active && !task.done)) activeId = old.active;
  }
  return { tasks, activeId, isPublic: false, shareLists: false };
}

export function createTaskStore() {
  let state = { tasks: [], activeId: '', isPublic: false, shareLists: false };
  let storageAvailable = true;

  function write() {
    if (!storageAvailable) return;
    try {
      localStorage.setItem(taskNotebookKey, JSON.stringify(state));
    } catch {
      storageAvailable = false;
    }
  }

  return {
    read(today) {
      if (!storageAvailable) return state;
      try {
        const value = parseSaved(localStorage.getItem(taskNotebookKey));
        if (Array.isArray(value?.tasks)) {
          const tasks = value.tasks.map(task => readTask(task, '')).filter(Boolean);
          const activeId = tasks.some(task => task.id === value.activeId && !task.done) ? value.activeId : '';
          state = { tasks, activeId, isPublic: Boolean(activeId && value.isPublic === true), shareLists: value.shareLists === true };
        } else {
          state = migrateTasks(today);
          if (state.tasks.length) write();
        }
      } catch {
        storageAvailable = false;
      }
      return state;
    },
    write
  };
}
