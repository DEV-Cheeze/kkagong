import { onLanguageChange, setAttribute, setText, t } from './localization.js';
import { hasPropColors, propColorFor, styleChoices } from './personal-style.js';

const colors = new Map(styleChoices.propColor);
const props = new Map(styleChoices.prop);
const modes = [['focus', '집중'], ['auto', '자동재생'], ['rest', '휴식']];
const rotationStep = Math.PI / 6;
const zoomStep = 1.18;

export function attachPropPicker({ current, onApply, onPreview }) {
  const get = id => document.getElementById(id);
  const page = get('self-props-page');
  const canvas = get('prop-preview-canvas');
  const apply = get('apply-prop');
  const list = get('prop-list');
  const cardTemplate = get('prop-card-template');
  const controls = get('prop-preview-controls');
  const modeButtons = [...page.querySelectorAll('[data-prop-mode-step]')];
  const modeCaption = get('prop-mode-caption');
  const empty = get('prop-preview-empty');
  const error = get('prop-preview-error');
  const feedback = get('prop-placement-feedback');
  const options = get('prop-options');
  const currentProp = get('current-prop');
  const previewName = get('prop-preview-name');
  const cards = new Map();
  const thumbnails = new Map();
  const waitingThumbnails = new Set();
  const pointers = new Map();
  const swatches = new Map();
  let visible = false;
  let selectedProp = 'none';
  let candidate = 'black';
  let modeIndex = 1;
  let hovered;
  let keyboardFocused;
  let playingThumbnail;
  let preview;
  let loading;
  let thumbnailRenderer;
  let thumbnailFrame = 0;
  let drawingThumbnail = false;
  let preparingProp;
  let applying;
  let clearPlacementFeedback;

  for (const id of colors.keys()) {
    const swatch = document.createElement('button');
    swatch.type = 'button';
    swatch.className = 'prop-option';
    swatch.dataset.color = id;
    swatch.addEventListener('click', () => {
      if (candidate === id) return;
      candidate = id;
      paintSelection();
      showPreview();
      updateThumbnail(selectedProp);
    });
    swatches.set(id, swatch);
    options.append(swatch);
  }

  for (const [id, label] of props) {
    const card = cardTemplate.content.firstElementChild.cloneNode(true);
    const thumbnail = card.querySelector('canvas');
    const hasModel = id !== 'none';
    card.dataset.prop = id;
    setText(card.querySelector('.prop-card-label'), label);
    thumbnail.hidden = !hasModel;
    card.querySelector('.prop-card-empty').toggleAttribute('hidden', hasModel);
    card.addEventListener('click', () => {
      if (id !== selectedProp) select(id);
      if (!hasModel && current().prop !== 'none') applySelection();
    });
    if (hasModel) {
      card.addEventListener('pointerenter', event => {
        if (event.pointerType === 'touch') return;
        hovered = id;
        updatePlayback();
      });
      card.addEventListener('pointerleave', () => {
        if (hovered === id) hovered = undefined;
        updatePlayback();
      });
      card.addEventListener('focus', () => {
        if (!card.matches(':focus-visible')) return;
        keyboardFocused = id;
        updatePlayback();
      });
      card.addEventListener('blur', () => {
        if (keyboardFocused === id) keyboardFocused = undefined;
        updatePlayback();
      });
    }
    cards.set(id, card);
    list.append(card);
  }

  function setMode(index) {
    modeIndex = (index + modes.length) % modes.length;
    setText(modeCaption, modes[modeIndex][1]);
    preview?.setMode(modes[modeIndex][0]);
  }

  function paintCurrent() {
    const { placed, prop, propColor } = current();
    let description = t(props.get(placed ? prop : 'none'));
    if (placed && hasPropColors(prop)) description = t('{prop} ({color})', { prop: description, color: t(colors.get(propColor)) });
    setText(currentProp, '현재 테이블 · {prop}', { prop: description });
    apply.disabled = selectedProp === 'none' || (placed && prop === selectedProp && propColor === candidate);
  }

  function paintSelection() {
    clearPlacementFeedback = undefined;
    feedback.textContent = '';
    paintCurrent();
    const hasModel = selectedProp !== 'none';
    setText(previewName, hasModel ? props.get(selectedProp) : '');
    previewName.hidden = !hasModel;
    canvas.hidden = !hasModel;
    controls.hidden = !hasModel;
    empty.hidden = hasModel;
    error.hidden = true;
    for (const [id, card] of cards) card.setAttribute('aria-pressed', String(id === selectedProp));
    options.hidden = !hasPropColors(selectedProp);
    for (const [id, swatch] of swatches) {
      swatch.hidden = propColorFor(selectedProp, id) !== id;
      const name = colors.get(id);
      setAttribute(swatch, 'aria-label', name);
      setAttribute(swatch, 'data-tooltip', name);
      swatch.setAttribute('aria-pressed', String(id === candidate));
    }
  }

  function showPlacementFeedback(message) {
    if (!visible) return;
    paintCurrent();
    setText(feedback, message);
    const clear = () => {
      if (clearPlacementFeedback !== clear) return;
      clearPlacementFeedback = undefined;
      if (!visible) return;
      paintCurrent();
      setText(feedback, '');
    };
    clearPlacementFeedback = clear;
    return clear;
  }

  async function applySelection() {
    const prop = selectedProp;
    const color = candidate;
    const request = preparingProp ?? new AbortController();
    if (applying === request) return;
    applying?.abort();
    applying = request;
    let message;
    try {
      message = await onApply(prop, color, request.signal);
    } finally {
      if (applying === request) applying = undefined;
    }
    if (!visible || request.signal.aborted) return;
    if (prop !== selectedProp || color !== candidate) {
      paintCurrent();
      return;
    }
    if (message) showPlacementFeedback(message);
    else {
      const applyFocused = document.activeElement === apply;
      paintCurrent();
      if (applyFocused && apply.disabled) cards.get(selectedProp).focus({ preventScroll: true });
    }
  }

  async function showPreview() {
    if (preparingProp !== applying) preparingProp?.abort();
    preparingProp = undefined;
    if (selectedProp === 'none') {
      preview?.hide();
      return;
    }
    const request = new AbortController();
    preparingProp = request;
    try {
      loading ??= import('./prop-preview.js').then(({ createPropPreview }) => createPropPreview(canvas));
      preview = await loading;
      if (!visible || request.signal.aborted) return;
      error.hidden = true;
      for (const control of modeButtons) control.disabled = false;
      preview.selectProp(selectedProp, candidate);
      preview.show();
      preview.setMode(modes[modeIndex][0]);
      preview.setAutoRotate(true);
      if (onPreview) {
        const { signal } = request;
        const prop = selectedProp;
        const color = candidate;
        const prepare = async () => {
          if (signal.aborted) return;
          try {
            await onPreview(prop, color, signal);
          } catch (failure) {
            console.warn(failure);
          }
        };
        requestAnimationFrame(() => {
          if (signal.aborted) return;
          if (typeof requestIdleCallback === 'function') requestIdleCallback(prepare, { timeout: 300 });
          else setTimeout(prepare, 0);
        });
      }
    } catch (failure) {
      loading = null;
      if (!request.signal.aborted && visible && selectedProp !== 'none') {
        error.hidden = false;
        for (const control of modeButtons) control.disabled = true;
      }
      console.warn(failure);
    }
  }

  function updateThumbnail(id) {
    const thumbnail = thumbnails.get(id);
    const color = id === selectedProp ? candidate : propColorFor(id, current().propColor);
    thumbnail?.selectProp(id, color);
  }

  async function showThumbnail(id) {
    try {
      if (!thumbnails.has(id)) {
        const { createPropPreview, createThumbnailRenderer } = await import('./prop-preview.js');
        if (!visible) return;
        thumbnailRenderer ??= await createThumbnailRenderer();
        if (!visible) return;
        const target = cards.get(id).querySelector('canvas');
        thumbnails.set(id, await createPropPreview(target, { thumbnailRenderer }));
      }
      if (!visible) return;
      const thumbnail = thumbnails.get(id);
      updateThumbnail(id);
      thumbnail.show();
      const playing = id === playingThumbnail;
      thumbnail.setMode(playing ? 'auto' : 'still');
      thumbnail.setAutoRotate(playing);
    } catch (failure) {
      console.warn(failure);
    }
  }

  function scheduleThumbnail() {
    if (!visible || thumbnailFrame || drawingThumbnail || !waitingThumbnails.size) return;
    // Give the browser a frame between model creation jobs when the book opens.
    thumbnailFrame = requestAnimationFrame(drawNextThumbnail);
  }

  async function drawNextThumbnail() {
    thumbnailFrame = 0;
    if (!visible || drawingThumbnail || !waitingThumbnails.size) return;
    const priority = waitingThumbnails.has(playingThumbnail) ? playingThumbnail : selectedProp;
    const id = waitingThumbnails.has(priority) ? priority : waitingThumbnails.values().next().value;
    waitingThumbnails.delete(id);
    drawingThumbnail = true;
    try {
      await showThumbnail(id);
    } finally {
      drawingThumbnail = false;
      scheduleThumbnail();
    }
  }

  function updatePlayback() {
    const next = hovered ?? keyboardFocused;
    if (!visible || playingThumbnail === next) return;
    const previous = thumbnails.get(playingThumbnail);
    previous?.setAutoRotate(false);
    previous?.setMode('still');
    playingThumbnail = next;
    const playing = thumbnails.get(next);
    playing?.setMode('auto');
    playing?.setAutoRotate(true);
  }

  function select(id) {
    const previous = selectedProp;
    selectedProp = id;
    candidate = propColorFor(id, current().propColor);
    modeIndex = 1;
    setText(modeCaption, modes[modeIndex][1]);
    paintSelection();
    showPreview();
    updateThumbnail(previous);
    updateThumbnail(id);
  }

  function open() {
    if (visible) return;
    visible = true;
    select(current().prop);
    for (const id of cards.keys()) if (id !== 'none') waitingThumbnails.add(id);
    drawNextThumbnail();
  }

  function close() {
    if (!visible) return;
    visible = false;
    if (preparingProp !== applying) preparingProp?.abort();
    preparingProp = undefined;
    cancelAnimationFrame(thumbnailFrame);
    thumbnailFrame = 0;
    waitingThumbnails.clear();
    hovered = keyboardFocused = playingThumbnail = undefined;
    pointers.clear();
    preview?.holdRotation(false);
    preview?.hide();
    for (const thumbnail of thumbnails.values()) thumbnail.hide();
  }

  onLanguageChange(() => { if (visible) paintCurrent(); });
  apply.addEventListener('click', applySelection);
  for (const control of modeButtons) {
    control.addEventListener('click', () => setMode(modeIndex + Number(control.dataset.propModeStep)));
  }
  canvas.addEventListener('wheel', event => {
    if (!preview || !event.deltaY) return;
    event.preventDefault();
    preview.zoomBy(zoomStep ** -Math.sign(event.deltaY));
  }, { passive: false });
  const arrows = {
    ArrowLeft: [-rotationStep, 0], ArrowRight: [rotationStep, 0],
    ArrowUp: [0, .16], ArrowDown: [0, -.16]
  };
  canvas.addEventListener('keydown', event => {
    if (event.key === '+' || event.key === '=' || event.key === '-') {
      event.preventDefault();
      preview?.zoomBy(event.key === '-' ? 1 / zoomStep : zoomStep);
      return;
    }
    if (!Object.hasOwn(arrows, event.key)) return;
    event.preventDefault();
    preview?.turn(...arrows[event.key]);
  });
  canvas.addEventListener('pointerdown', event => {
    if (!preview || pointers.size === 2 || event.button !== 0) return;
    canvas.focus({ preventScroll: true });
    canvas.setPointerCapture(event.pointerId);
    pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
    preview.holdRotation(true);
  });
  canvas.addEventListener('pointermove', event => {
    const previous = pointers.get(event.pointerId);
    if (!previous) return;
    const next = { x: event.clientX, y: event.clientY };
    pointers.set(event.pointerId, next);
    if (pointers.size === 1) {
      preview.turn((previous.x - next.x) * .014, (next.y - previous.y) * .010);
    } else {
      const other = [...pointers.values()].find(point => point !== next);
      const before = Math.hypot(previous.x - other.x, previous.y - other.y);
      const distance = Math.hypot(next.x - other.x, next.y - other.y);
      if (before > 0) preview.zoomBy(distance / before);
    }
  });
  canvas.addEventListener('lostpointercapture', event => {
    if (pointers.delete(event.pointerId) && !pointers.size) preview?.holdRotation(false);
  });
  const observer = new ResizeObserver(() => {
    preview?.resize();
    for (const thumbnail of thumbnails.values()) thumbnail.resize();
  });
  for (const target of page.querySelectorAll('canvas')) observer.observe(target);
  return { open, close, showPlacementFeedback, redrawPreview: () => preview?.redraw() };
}
