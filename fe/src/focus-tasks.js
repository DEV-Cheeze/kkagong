import { cloneLocalized, setAttribute } from './localization.js';
import { attachTaskDrag } from './task-drag.js';

export function attachFocusTasks({ addTask, finishTask, chooseTask, removeTask, moveTask, canDrag }) {
  const list = document.getElementById('focus-task-list');
  const empty = document.getElementById('focus-task-empty');
  const template = document.getElementById('focus-task-row-template');
  const form = document.getElementById('focus-task-add');
  const input = document.getElementById('focus-task-input');
  const panelToggle = document.getElementById('focus-tasks-toggle');
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  const taskDrag = attachTaskDrag(list, { moveTask, canStart: canDrag });

  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (input.readOnly) return;
    const title = input.value.trim();
    if (!title) {
      input.value = '';
      input.reportValidity();
      return;
    }
    input.readOnly = true;
    try { if (await addTask(title)) form.reset(); }
    finally { input.readOnly = false; }
    input.focus();
  });

  function makeRow(task, activeId, canReorder) {
    const row = cloneLocalized(template);
    const checkbox = row.querySelector('input');
    const pick = row.querySelector('.focus-task-pick');
    const remove = row.querySelector('.focus-task-delete');
    const active = task.id === activeId;
    const action = active ? '지금 할 일 해제' : '지금 하기';

    row.dataset.taskId = task.id;
    row.dataset.done = String(task.done);
    row.querySelector('.focus-task-title-text').textContent = task.title;
    if (canReorder && !task.done && !active) taskDrag.bind(row, row.querySelector('.focus-task-title'));
    checkbox.checked = task.done;
    setAttribute(checkbox, 'aria-label', task.done ? '{task} 완료 취소' : '{task} 완료', { task: task.title });
    checkbox.addEventListener('change', () => finishTask(task.id, checkbox.checked));
    pick.hidden = task.done;
    setAttribute(pick, 'aria-label', active ? '{task} 지금 할 일 해제' : '{task} 지금 하기', { task: task.title });
    pick.setAttribute('aria-pressed', String(active));
    setAttribute(pick, 'data-tooltip', action);
    pick.addEventListener('click', () => chooseTask(task.id, active));
    setAttribute(remove, 'aria-label', '{task} 삭제', { task: task.title });
    remove.addEventListener('click', () => removeTask(task.id));
    return row;
  }

  function clearCompletion(event) {
    if (event.animationName === 'strike-task') event.target.closest('.focus-task-row')?.classList.remove('focus-task-completing');
  }

  list.addEventListener('animationend', clearCompletion);
  list.addEventListener('animationcancel', clearCompletion);

  return function render(tasks, activeId) {
    taskDrag.cancel();
    const focused = document.activeElement;
    const focusedRow = list.contains(focused) ? focused.closest('.focus-task-row') : null;
    const ordered = [...tasks].sort((a, b) => Number(a.done) - Number(b.done));
    const canReorder = ordered.filter(task => !task.done && task.id !== activeId).length > 1;
    const previousRows = [...list.children];
    const currentRows = new Map(previousRows.map(row => [row.dataset.taskId, row]));
    const animate = !reducedMotion.matches && list.closest('dialog').open && !list.closest('[inert]');
    const completedIds = new Set(animate
      ? tasks.filter(task => task.done && currentRows.get(task.id)?.dataset.done === 'false').map(task => task.id) : []);
    const previousTops = completedIds.size
      ? new Map([...currentRows].map(([id, row]) => [id, row.getBoundingClientRect().top])) : null;
    const rows = ordered.map(task => {
      const row = makeRow(task, activeId, canReorder);
      row.classList.toggle('focus-task-completing', completedIds.has(task.id));
      return row;
    });
    list.replaceChildren(...rows);
    empty.hidden = ordered.length > 0;

    if (previousTops) {
      for (const row of rows) {
        const top = previousTops.get(row.dataset.taskId);
        if (top === undefined) continue;
        const offset = top - row.getBoundingClientRect().top;
        if (offset) row.animate([{ transform: `translateY(${offset}px)` }, { transform: 'translateY(0)' }],
          { delay: 240, duration: 180, fill: 'backwards', easing: 'ease-out' });
      }
    }

    if (focusedRow) {
      const control = ['input', '.focus-task-pick', '.focus-task-delete'].find(selector => focused.matches(selector));
      const nearestIndex = Math.min(previousRows.indexOf(focusedRow), rows.length - 1);
      const nextRow = rows.find(row => row.dataset.taskId === focusedRow.dataset.taskId) ?? rows[nearestIndex];
      const next = nextRow?.querySelector(control + ':not([hidden])');
      (next ?? panelToggle).focus({ preventScroll: true });
    }
  };
}
