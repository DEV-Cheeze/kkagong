const VISIBLE_ROWS = 5;
const ROWS_ABOVE_CENTER = 3;
const ROWS_IN_REEL = 2 * ROWS_ABOVE_CENTER + 1;

export const formatWheelValue = value => String(value).padStart(2, '0');

export function isWheelValue(value, max) {
  const number = Number(value);
  return value.trim() !== '' && Number.isInteger(number) && number >= 0 && number <= max;
}

export function attachDurationWheel(viewport, max, onValue) {
  const input = viewport.querySelector('input');
  const reel = viewport.querySelector('.duration-reel');
  const rows = Array.from({ length: ROWS_IN_REEL }, () => document.createElement('span'));
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  reel.append(...rows);
  input.max = max;

  const wrap = step => ((step % (max + 1)) + max + 1) % (max + 1);
  const rowHeight = () => viewport.clientHeight / VISIBLE_ROWS;
  let position = 0;
  let target = 0;
  let drawnStep;
  let frame = 0;
  let lastFrame = 0;
  let snap = 0;
  let drag;
  let ignoreClick = false;

  function writeDraft() {
    input.removeAttribute('aria-invalid');
    onValue(input.value);
  }

  function paint(syncInput = false) {
    const step = Math.round(position);
    const offset = position - step;
    reel.style.setProperty('--wheel-offset', String(-offset));
    for (const [index, row] of rows.entries()) {
      const relative = index - ROWS_ABOVE_CENTER;
      if (drawnStep !== step) row.textContent = formatWheelValue(wrap(step + relative));
      const distance = Math.abs(relative - offset);
      row.style.opacity = String(Math.max(.12, 1 - distance * .31));
      row.style.transform = 'scale(' + Math.max(.74, 1 - distance * .115) + ')';
    }
    drawnStep = step;
    if (syncInput) {
      const value = formatWheelValue(wrap(step));
      if (input.value !== value) {
        input.value = value;
        writeDraft();
      }
    }
  }

  function stopAnimation() {
    cancelAnimationFrame(frame);
    clearTimeout(snap);
    frame = lastFrame = snap = 0;
    viewport.removeAttribute('data-spinning');
  }

  function stop() {
    stopAnimation();
    const pointer = drag?.id;
    drag = null;
    if (pointer !== undefined && viewport.hasPointerCapture(pointer)) viewport.releasePointerCapture(pointer);
  }

  function setValue(value) {
    stop();
    position = target = isWheelValue(value, max) ? Number(value) : 0;
    if (input.value !== value) input.value = value;
    paint();
  }

  function commit() {
    if (!frame && !snap && !drag?.moved) return;
    setValue(formatWheelValue(wrap(Math.round(target))));
    writeDraft();
  }

  function advanceFrame(now) {
    const elapsed = lastFrame ? Math.min(40, now - lastFrame) : 16;
    lastFrame = now;
    position += (target - position) * (1 - Math.exp(-elapsed / 45));
    if (Math.abs(target - position) < .015) {
      position = target;
      frame = lastFrame = 0;
      if (!snap) viewport.removeAttribute('data-spinning');
    } else {
      frame = requestAnimationFrame(advanceFrame);
    }
    paint(true);
  }

  function rollTo(next) {
    target = next;
    if (reducedMotion.matches) {
      cancelAnimationFrame(frame);
      frame = lastFrame = 0;
      position = target;
      viewport.removeAttribute('data-spinning');
      paint(true);
      return;
    }
    viewport.setAttribute('data-spinning', '');
    if (!frame) frame = requestAnimationFrame(advanceFrame);
  }

  function stepBy(count) {
    clearTimeout(snap);
    snap = 0;
    rollTo(Math.round(target) + count);
  }

  input.addEventListener('input', () => {
    setValue(input.value);
    writeDraft();
  });
  input.addEventListener('focus', () => {
    commit();
    input.select();
  });
  input.addEventListener('blur', () => {
    if (isWheelValue(input.value, max)) input.value = formatWheelValue(Number(input.value));
  });
  input.addEventListener('keydown', event => {
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
    event.preventDefault();
    stepBy(event.key === 'ArrowUp' ? 1 : -1);
  });

  viewport.addEventListener('wheel', event => {
    if (!event.deltaY || drag?.moved) return;
    event.preventDefault();
    const units = event.deltaMode === 0 ? event.deltaY / 90 : event.deltaMode === 1 ? event.deltaY / 3 : event.deltaY * VISIBLE_ROWS;
    clearTimeout(snap);
    snap = setTimeout(() => {
      snap = 0;
      rollTo(Math.round(target));
    }, 90);
    rollTo(target + Math.max(-6, Math.min(6, units)));
  }, { passive: false });

  viewport.addEventListener('pointerdown', event => {
    if (!event.isPrimary || event.button !== 0 || event.target === input) return;
    ignoreClick = false;
    drag = { id: event.pointerId, y: event.clientY, at: event.timeStamp, speed: 0, moved: false };
  });
  viewport.addEventListener('pointermove', event => {
    if (drag?.id !== event.pointerId) return;
    const height = rowHeight();
    if (!height) return;
    const distance = drag.y - event.clientY;
    if (!drag.moved) {
      if (Math.abs(distance) < 4) return;
      stopAnimation();
      viewport.setPointerCapture(event.pointerId);
      if (!reducedMotion.matches) viewport.setAttribute('data-spinning', '');
      drag.moved = ignoreClick = true;
    }
    const steps = distance / height;
    drag.speed = steps / Math.max(16, event.timeStamp - drag.at);
    drag.y = event.clientY;
    drag.at = event.timeStamp;
    position += steps;
    target = position;
    paint(true);
  });
  function endDrag(event, coast = false) {
    if (drag?.id !== event.pointerId) return;
    const { moved, speed, at } = drag;
    drag = null;
    if (!moved) return;
    const momentum = coast && !reducedMotion.matches && event.timeStamp - at < 100 ? speed * 100 : 0;
    rollTo(Math.round(position + Math.max(-7, Math.min(7, momentum))));
  }
  viewport.addEventListener('pointerup', event => endDrag(event, true));
  viewport.addEventListener('pointercancel', event => endDrag(event));
  viewport.addEventListener('pointerleave', event => {
    if (!viewport.hasPointerCapture(event.pointerId)) endDrag(event);
  });
  viewport.addEventListener('lostpointercapture', event => endDrag(event));
  viewport.addEventListener('click', event => {
    if (ignoreClick) {
      ignoreClick = false;
      return;
    }
    const height = rowHeight();
    if (event.target === input || !height) return;
    const row = Math.floor((event.clientY - viewport.getBoundingClientRect().top) / height);
    const step = row - Math.floor(VISIBLE_ROWS / 2);
    if (step === 0) input.focus();
    else stepBy(step);
  });

  return { input, setValue, commit, stop };
}
