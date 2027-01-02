import { attachFocusVisualizer } from './focus-visualizer.js';

const controlsIdleMs = 2800;

export function attachFocusTimer({ roomAudio, onOpen, onClosing }) {
  const screen = document.getElementById('timer-focus-screen');
  const layout = screen.querySelector('.focus-screen-layout');
  const main = screen.querySelector('.focus-screen-main');
  const dismiss = document.getElementById('focus-screen-exit');
  const taskPanel = document.getElementById('focus-tasks');
  const taskEntry = document.getElementById('focus-task-entry');
  const taskInput = document.getElementById('focus-task-input');
  const audioPanel = document.getElementById('focus-audio');
  const [cafeMusicLabel, nowPlayingLabel] = audioPanel.querySelector('.focus-audio-title').children;
  const audioControls = [audioPanel.querySelector('.focus-audio-settings'), document.getElementById('focus-visualizer-toggle')];
  const panels = [taskPanel, audioPanel].map(panel => ({
    panel, toggle: document.querySelector('[aria-controls="' + panel.id + '"]')
  }));
  const refreshAudio = attachFocusVisualizer({ screen, roomAudio });
  let opener;
  let idleTimer = 0;
  let idleAt = 0;

  function showPanel(selected) {
    main.toggleAttribute('data-panel-open', Boolean(selected));
    for (const { panel, toggle } of panels) {
      const active = panel === selected;
      if (selected) panel.hidden = !active;
      panel.inert = !active;
      toggle.setAttribute('aria-expanded', String(active));
    }
  }

  function setAudioQuiet(quiet) {
    if (audioPanel.hasAttribute('data-quiet') === quiet) return;
    audioPanel.toggleAttribute('data-quiet', quiet);
    cafeMusicLabel.setAttribute('aria-hidden', String(quiet));
    nowPlayingLabel.setAttribute('aria-hidden', String(!quiet));
    for (const control of audioControls) control.inert = quiet;
  }

  function hideIdleActions() {
    const remaining = idleAt - performance.now();
    if (remaining > 0) {
      idleTimer = window.setTimeout(hideIdleActions, remaining);
      return;
    }
    idleTimer = 0;
    screen.dataset.actionsIdle = '';
    if (!audioPanel.inert && !audioPanel.querySelector(':focus-visible, .timer-chime-popover:popover-open')) setAudioQuiet(true);
    if (!taskPanel.inert && !taskEntry.matches(':focus-within') && !taskInput.readOnly) taskEntry.inert = true;
  }

  function showActions() {
    if (!screen.open || screen.hasAttribute('data-closing')) return;
    if (screen.hasAttribute('data-actions-idle')) {
      screen.removeAttribute('data-actions-idle');
      setAudioQuiet(false);
      taskEntry.inert = false;
    }
    idleAt = performance.now() + controlsIdleMs;
    if (!idleTimer) idleTimer = window.setTimeout(hideIdleActions, controlsIdleMs);
  }

  function open(event) {
    if (screen.open) return;
    opener = event.currentTarget;
    onOpen();
    showPanel(taskPanel);
    delete screen.dataset.fullscreenReopen;
    screen.showModal();
    showActions();
    refreshAudio();
  }

  async function close() {
    if (!screen.open || screen.hasAttribute('data-closing')) return;
    screen.dataset.closing = '';
    layout.inert = true;
    window.clearTimeout(idleTimer);
    idleTimer = 0;
    refreshAudio();
    onClosing();
    await Promise.allSettled(layout.getAnimations().map(animation => animation.finished));
    screen.close();
    layout.inert = false;
    delete screen.dataset.closing;
    opener?.focus({ preventScroll: true });
  }

  for (const button of document.querySelectorAll('[data-open-focus-timer]')) button.addEventListener('click', open);
  for (const { panel, toggle } of panels) toggle.addEventListener('click', () => {
    showPanel(panel.inert ? panel : null);
    showActions();
  });
  dismiss.addEventListener('click', close);
  screen.addEventListener('pointermove', showActions, { passive: true });
  screen.addEventListener('pointerdown', showActions, { passive: true });
  screen.addEventListener('wheel', showActions, { passive: true });
  screen.addEventListener('keydown', event => {
    if (event.key !== 'Escape') return;
    const volume = screen.querySelector('.timer-chime-popover:popover-open');
    if (!volume) return;
    event.preventDefault();
    volume.hidePopover();
  });
  taskEntry.addEventListener('focusout', event => {
    if (!taskEntry.contains(event.relatedTarget)) showActions();
  });
  document.addEventListener('keydown', showActions);
  screen.addEventListener('close', () => {
    if (screen.open) return;
    window.clearTimeout(idleTimer);
    idleTimer = 0;
    refreshAudio();
  });
  screen.addEventListener('cancel', event => {
    event.preventDefault();
    close();
  });
  return refreshAudio;
}
