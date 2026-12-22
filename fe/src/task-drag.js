import { setAttribute } from './localization.js';

const dragType = 'application/x-sweetsants-task';

export function attachTaskDrag(list, { moveTask, canStart, scroller = list, currentCard, chooseTask }) {
  let drag;
  let marked;
  let scrollFrame = 0;

  function setTarget(target) {
    if (marked?.element === target?.element && marked?.position === target?.position) return;
    marked?.element.removeAttribute('data-task-drop');
    marked = target;
    if (target) target.element.dataset.taskDrop = target.position;
  }

  function targetAt(element, y) {
    if (currentCard?.contains(element)) return { element: currentCard, position: 'current' };
    const row = element?.closest('[data-task-reorderable]');
    if (!row || row === drag.row || row.parentElement !== list) return;
    const { top, height } = row.getBoundingClientRect();
    return { element: row, position: y < top + height / 2 ? 'before' : 'after' };
  }

  function cancel() {
    const previous = drag;
    drag = null;
    setTarget(null);
    cancelAnimationFrame(scrollFrame);
    scrollFrame = 0;
    previous?.row.classList.remove('task-dragging');
    if (previous?.handle?.hasPointerCapture(previous.pointerId)) previous.handle.releasePointerCapture(previous.pointerId);
  }

  function drop(target) {
    const { row } = drag;
    cancel();
    if (!target) return;
    if (target.position === 'current') chooseTask(row.dataset.taskId);
    else moveTask(row.dataset.taskId, target.element.dataset.taskId, target.position === 'after');
  }

  function scrollNearPointer() {
    scrollFrame = 0;
    const { x, y } = drag.point;
    const bounds = scroller.getBoundingClientRect();
    if (x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom) return;
    const edge = Math.min(26, bounds.height / 4);
    const delta = Math.max(0, edge - (bounds.bottom - y)) - Math.max(0, edge - (y - bounds.top));
    const before = scroller.scrollTop;
    scroller.scrollTop += Math.round(delta / 3);
    if (scroller.scrollTop === before) return;
    setTarget(targetAt(document.elementFromPoint(x, y), y));
    scrollFrame = requestAnimationFrame(scrollNearPointer);
  }

  function allowDrop(event) {
    if (!drag || drag.handle || !event.dataTransfer) return;
    const target = targetAt(event.target, event.clientY);
    setTarget(target);
    if (!target) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = 'move';
  }

  for (const surface of [list, currentCard].filter(Boolean)) {
    surface.addEventListener('dragenter', allowDrop);
    surface.addEventListener('dragover', allowDrop);
    surface.addEventListener('dragleave', event => {
      if (!surface.contains(event.relatedTarget) && surface.contains(marked?.element)) setTarget(null);
    });
    surface.addEventListener('drop', event => {
      if (!drag || drag.handle || event.dataTransfer?.getData(dragType) !== drag.row.dataset.taskId) return;
      event.preventDefault();
      drop(targetAt(event.target, event.clientY));
    });
  }

  function bind(row, source) {
    row.dataset.taskReorderable = '';
    const handle = row.querySelector('.task-reorder');
    handle.hidden = false;
    setAttribute(handle, 'data-tooltip', '드래그해서 순서를 바꿔요.');

    source.draggable = true;
    source.addEventListener('dragstart', event => {
      if (!canStart() || !event.dataTransfer) {
        event.preventDefault();
        return;
      }
      cancel();
      drag = { row };
      row.classList.add('task-dragging');
      event.dataTransfer.effectAllowed = 'move';
      event.dataTransfer.setData(dragType, row.dataset.taskId);
    });
    source.addEventListener('dragend', () => { if (drag?.row === row) cancel(); });

    handle.addEventListener('pointerdown', event => {
      if (!canStart() || drag || !event.isPrimary || event.button !== 0) return;
      handle.setPointerCapture(event.pointerId);
      drag = { row, handle, pointerId: event.pointerId };
      row.classList.add('task-dragging');
    });
    handle.addEventListener('pointermove', event => {
      if (drag?.pointerId !== event.pointerId) return;
      drag.point = { x: event.clientX, y: event.clientY };
      setTarget(targetAt(document.elementFromPoint(event.clientX, event.clientY), event.clientY));
      if (!scrollFrame) scrollFrame = requestAnimationFrame(scrollNearPointer);
    });
    handle.addEventListener('pointerup', event => {
      if (drag?.pointerId === event.pointerId) drop(targetAt(document.elementFromPoint(event.clientX, event.clientY), event.clientY));
    });
    for (const name of ['pointercancel', 'lostpointercapture']) {
      handle.addEventListener(name, event => { if (drag?.pointerId === event.pointerId) cancel(); });
    }
  }

  return { bind, cancel, get active() { return Boolean(drag); } };
}
