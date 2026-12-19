import { cloneLocalized } from './localization.js';
export function createTaskRow(template, { title, done }) {
  const row = cloneLocalized(template);
  row.classList.toggle('task-done', done);
  row.querySelector('.task-title').textContent = title;
  row.querySelector('input').checked = done;
  return row;
}
