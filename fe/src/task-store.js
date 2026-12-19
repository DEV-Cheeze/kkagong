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

function readTask(value, fallbackDate) {
  const date = offsetTaskDate(value?.date, 0) || fallbackDate;
  const title = typeof value?.title === 'string' ? value.title : value?.text;
  if (!date || !value?.id || typeof value.id !== 'string' || typeof title !== 'string' || !title.trim()) return null;
  const done = value.done === true;
  const stamp = value.completedAt;
  const completedAt = done && Number.isSafeInteger(stamp) && stamp > 0 && stamp <= latestCompletion ? stamp : null;
  return { id: value.id, title, date, start: timeOrEmpty(value.start), end: timeOrEmpty(value.end), done, completedAt };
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
