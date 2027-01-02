import { cheerMessages } from './cheer-note-design.js';
import { cheerSendCooldownMs, createCheerMessageIcon } from './cheer-notes.js';
import { setAttribute, setText } from './localization.js';

export function attachGuestActions({ viewport, fallbackFocus, onSelection, onProfile, onCheer, getCooldownUntil,
  showsTask = () => false }) {
  const byId = id => document.getElementById(id);
  const menu = byId('guest-actions');
  const profile = byId('guest-action-profile');
  const cheer = byId('guest-action-cheer');
  const cooldown = byId('cheer-cooldown');
  const choices = byId('cheer-messages');
  const status = byId('guest-action-status');
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  let pending = false;
  let cooldownAnimation;
  let cooldownTimer;
  let markers = [];
  let selection;
  let sentBubble;
  let sentBubbleTimeout;
  let menuWidth = 0;
  let menuHeight = 0;
  // Keep room for the icon row when choosing which side of the name to use.
  const expandedBubbleHeight = 81;

  function clearSelection(restoreFocus) {
    const { trigger } = selection;
    selection = null;
    menu.inert = true;
    onSelection(null);
    if (restoreFocus) (trigger?.isConnected && !trigger.hidden ? trigger : fallbackFocus).focus({ preventScroll: true });
  }

  function hideSentBubble() {
    if (!sentBubble) return;
    clearTimeout(sentBubbleTimeout);
    sentBubble = null;
    menu.hidden = true;
    menu.removeAttribute('data-sent');
    menu.style.removeProperty('--cheer-start-width');
    menu.style.removeProperty('--cheer-start-height');
    menu.style.removeProperty('--cheer-circle-size');
    menu.style.removeProperty('--cheer-offset-x');
    menu.style.removeProperty('--cheer-offset-y');
  }

  function close(restoreFocus = false) {
    hideSentBubble();
    if (!selection) return false;
    menu.hidden = true;
    clearSelection(restoreFocus);
    return true;
  }

  function showSentBubble() {
    const restoreFocus = menu.contains(document.activeElement) || document.activeElement === document.body;
    const width = menu.offsetWidth;
    const height = menu.offsetHeight;
    const circleSize = height - choices.offsetHeight - status.offsetHeight;
    sentBubble = { id: selection.id, width, height, circleSize };
    menu.style.setProperty('--cheer-start-width', `${width}px`);
    menu.style.setProperty('--cheer-start-height', `${height}px`);
    menu.style.setProperty('--cheer-circle-size', `${circleSize}px`);
    menu.setAttribute('data-sent', '');
    clearSelection(restoreFocus);
    sentBubbleTimeout = setTimeout(hideSentBubble, 1750);
    place();
  }

  function bubblePosition(point, width, height, viewWidth, viewHeight, gap) {
    const x = (1 + point.x) * viewWidth / 2;
    const y = (1 - point.y) * viewHeight / 2;
    const left = Math.max(6, Math.min(x - width / 2, viewWidth - width - 6));
    const above = y - height - gap;
    const below = y - Math.max(height, expandedBubbleHeight) - gap < 6;
    const top = below ? Math.max(6, Math.min(y + 12, viewHeight - height - 6)) : above;
    const tail = Math.round(Math.max(8, Math.min(x - left, width - 8)));
    return { left: Math.round(left), top: Math.round(top), tail, below };
  }

  function setMenuProperty(name, value) {
    if (menu.style.getPropertyValue(name) !== value) menu.style.setProperty(name, value);
  }

  function place(measure = false) {
    const target = sentBubble ?? selection;
    if (!target) return;
    const point = markers.find(({ id }) => id === target.id)?.point;
    if (!point || Math.abs(point.x) >= .98 || Math.abs(point.y) >= .97) {
      close(menu.contains(document.activeElement));
      return;
    }
    if (menu.hidden) {
      menu.hidden = false;
      menu.inert = false;
      measure = true;
    }
    if (measure && !sentBubble) {
      menuWidth = menu.offsetWidth;
      menuHeight = menu.offsetHeight;
    }
    const { clientWidth, clientHeight } = viewport;
    const gap = showsTask(target.id) ? 54 : 42;
    const { left, top, tail, below } = bubblePosition(
      point, sentBubble?.width ?? menuWidth, sentBubble?.height ?? menuHeight, clientWidth, clientHeight, gap
    );
    const position = `translate(${left}px, ${top}px)`;
    if (menu.style.transform !== position) menu.style.transform = position;
    setMenuProperty('--speech-tail-x', `${tail}px`);
    if (sentBubble) {
      const { circleSize } = sentBubble;
      const final = bubblePosition(point, circleSize, circleSize, clientWidth, clientHeight, gap);
      setMenuProperty('--cheer-offset-x', `${final.left - left}px`);
      setMenuProperty('--cheer-offset-y', `${final.top - top}px`);
      menu.toggleAttribute('data-tail-above', final.below);
    } else {
      menu.toggleAttribute('data-tail-above', below);
    }
  }

  function updateCooldown() {
    clearTimeout(cooldownTimer);
    cooldownAnimation?.cancel();
    const remaining = Math.max(0, getCooldownUntil() - Date.now());
    const cooling = remaining > 0;
    const unavailable = pending || cooling;
    cooldown.hidden = !cooling;
    if (cooling) {
      cooldownAnimation = cooldown.animate([
        { '--cheer-cooldown-angle': '0deg' }, { '--cheer-cooldown-angle': '360deg' }
      ], { duration: cheerSendCooldownMs, easing: reducedMotion.matches ? 'steps(30, end)' : 'linear', fill: 'both' });
      cooldownAnimation.currentTime = Math.max(0, cheerSendCooldownMs - remaining);
      cooldownTimer = setTimeout(updateCooldown, remaining);
      if (selection && !pending && !choices.inert) showChoices(false, false);
    }
    cheer.setAttribute('aria-disabled', String(unavailable));
    for (const button of choices.children) button.disabled = unavailable;
    choices.setAttribute('aria-busy', String(pending));
    return unavailable;
  }

  function showChoices(open, focus) {
    const moveFocus = focus || (!open && choices.contains(document.activeElement));
    choices.inert = !open;
    profile.inert = open;
    menu.toggleAttribute('data-cheering', open);
    cheer.setAttribute('aria-expanded', String(open));
    place(true);
    if (moveFocus && selection) (open ? choices.querySelector('button:not(:disabled)') ?? cheer : cheer).focus({ preventScroll: true });
  }

  function showStatus(message) {
    status.hidden = !message;
    setText(status, message);
    place(true);
  }

  for (const [index, [id, { label }]] of Object.entries(cheerMessages).entries()) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'cheer-choice';
    button.dataset.message = id;
    button.style.setProperty('--cheer-order', index);
    setAttribute(button, 'aria-label', label);
    setAttribute(button, 'data-tooltip', label);
    button.dataset.tooltipPlacement = 'below';
    button.append(createCheerMessageIcon(id));
    button.addEventListener('click', async () => {
      const target = selection;
      if (!target || updateCooldown()) return;
      const focused = document.activeElement === button;
      let retry = false;
      pending = true;
      updateCooldown();
      showStatus('쪽지를 보내고 있어요.');
      try {
        const sent = await onCheer(target, id);
        if (selection === target) {
          if (sent) showSentBubble();
          else showStatus('');
        }
      } catch (error) {
        if (selection === target) {
          showStatus(error.message || '쪽지를 보내지 못했어요.');
          retry = focused;
        }
      } finally {
        pending = false;
        updateCooldown();
        if (retry && document.activeElement === document.body) button.focus({ preventScroll: true });
      }
    });
    choices.append(button);
  }

  profile.addEventListener('click', () => {
    if (!selection) return;
    const { id, trigger } = selection;
    close();
    onProfile(id, trigger);
  });
  cheer.addEventListener('click', event => {
    if (!updateCooldown()) showChoices(choices.inert, event.detail === 0);
  });
  menu.addEventListener('animationend', event => {
    if (event.target === menu && event.animationName === 'cheer-sent-fade') hideSentBubble();
  });
  new ResizeObserver(() => place(true)).observe(menu);
  document.addEventListener('pointerdown', event => {
    if (selection && !menu.contains(event.target)) close();
  });

  return {
    get selected() { return selection?.id; },
    open({ id, nickname }, trigger) {
      hideSentBubble();
      selection = { id, nickname, trigger };
      onSelection(id);
      status.hidden = true;
      showChoices(false, false);
      updateCooldown();
      if (!menu.hidden && trigger !== fallbackFocus) profile.focus({ preventScroll: true });
    },
    update(next) { markers = next; place(); },
    updateCooldown,
    close
  };
}
