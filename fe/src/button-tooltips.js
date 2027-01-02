const controlSelector = 'button, [data-tooltip]';
const edge = 8;
const gap = 12;

function controlAt(element) {
  return element?.closest?.(controlSelector);
}

function controlName(control) {
  const description = control.hasAttribute('data-tooltip-while-pressed') && control.getAttribute('aria-description');
  const named = control.dataset.tooltip || description || control.getAttribute('aria-label');
  if (named) return named.trim();
  const labelIds = control.getAttribute('aria-labelledby');
  if (labelIds) {
    const labels = labelIds.split(/\s+/).map(id => document.getElementById(id)?.textContent.trim()).filter(Boolean);
    if (labels.length) return labels.join(' ');
  }
  return control.textContent.trim().replace(/\s+/g, ' ');
}

export function attachButtonTooltips() {
  const tooltip = document.createElement('div');
  tooltip.className = 'button-tooltip';
  tooltip.hidden = true;
  tooltip.setAttribute('aria-hidden', 'true');
  let active;
  let width = 0;
  let height = 0;
  let lastX = 0;
  let lastY = 0;
  const watchLabel = new MutationObserver(() => {
    if (active) show(active, lastX, lastY);
  });

  function hide() {
    if (tooltip.hidden) return;
    watchLabel.disconnect();
    tooltip.hidden = true;
    active = null;
  }

  function show(control, x, y) {
    const name = controlName(control);
    if (!name) {
      hide();
      return;
    }
    if (active !== control) {
      watchLabel.disconnect();
      watchLabel.observe(control, { attributes: true, attributeFilter: ['data-tooltip'] });
    }
    lastX = x;
    lastY = y;
    const badgeStyle = control.dataset.tooltipBadge;
    const badge = badgeStyle !== undefined;
    if (active !== control || tooltip.textContent !== name) {
      const parent = control.closest('dialog[open]') ?? document.body;
      if (tooltip.parentElement !== parent) parent.append(tooltip);
      active = control;
      tooltip.textContent = name;
      if (badge) {
        tooltip.dataset.tooltipBadge = badgeStyle;
        tooltip.style.setProperty('--badge-position', control.style.backgroundPosition);
      } else delete tooltip.dataset.tooltipBadge;
      if (badgeStyle === 'streak') tooltip.dataset.streakTier = control.dataset.streakTier;
      else delete tooltip.dataset.streakTier;
      tooltip.hidden = false;
      width = tooltip.offsetWidth;
      height = tooltip.offsetHeight;
    }

    let left = x - width - gap;
    let top = y - height / 2;
    let badgeCenter;
    const placement = badge ? 'above' : control.dataset.tooltipPlacement;
    if (placement === 'above' || placement === 'below') {
      const anchor = control.getBoundingClientRect();
      const below = anchor.top < height + gap + edge ||
        (placement === 'below' && anchor.bottom + gap + height <= window.innerHeight - edge);
      badgeCenter = anchor.left + anchor.width / 2;
      left = badgeCenter - width / 2;
      top = below ? anchor.bottom + gap : anchor.top - height - gap;
      if (badge) tooltip.toggleAttribute('data-badge-below', below);
    } else if (left < edge) {
      top = y >= height + gap + edge ? y - height - gap : y + gap;
    }
    const clampedLeft = Math.max(edge, Math.min(left, window.innerWidth - width - edge));
    const clampedTop = Math.max(edge, Math.min(top, window.innerHeight - height - edge));
    if (badge) {
      const tail = Math.max(8, Math.min(width - 8, badgeCenter - clampedLeft));
      tooltip.style.setProperty('--badge-tail-x', `${Math.round(tail)}px`);
    }
    tooltip.style.transform = 'translate(' + Math.round(clampedLeft) + 'px,' + Math.round(clampedTop) + 'px)';
  }

  function trackPointer(event) {
    if (event.pointerType !== 'mouse') return;
    const control = controlAt(event.target);
    if (!control || (event.buttons && !control.hasAttribute('data-tooltip-while-pressed'))) hide();
    else show(control, event.clientX, event.clientY);
  }

  document.addEventListener('pointerover', trackPointer);
  document.addEventListener('pointermove', trackPointer, { passive: true });
  document.addEventListener('pointerout', event => {
    if (active && controlAt(event.relatedTarget) !== active) hide();
  });
  document.addEventListener('pointerdown', event => {
    if (event.pointerType === 'mouse' && controlAt(event.target)?.hasAttribute('data-tooltip-while-pressed')) trackPointer(event);
    else hide();
  });
  document.addEventListener('click', event => {
    if (event.pointerType !== 'mouse') return;
    const control = controlAt(document.elementFromPoint(event.clientX, event.clientY));
    if (control) show(control, event.clientX, event.clientY);
  });
  document.addEventListener('focusin', event => {
    const control = controlAt(event.target);
    if (!control?.matches(':focus-visible')) return;
    const { left, top, height } = control.getBoundingClientRect();
    show(control, left, top + height / 2);
  });
  document.addEventListener('focusout', event => {
    if (controlAt(event.target) === active) hide();
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape') hide();
  });
  document.addEventListener('scroll', hide, { capture: true, passive: true });
  window.addEventListener('blur', hide);
  window.addEventListener('resize', hide);
}
