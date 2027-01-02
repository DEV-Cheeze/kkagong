import { coffeeMenu, validCoffee } from './coffee-menu.js';
import { createEntryCoffeeArt } from './entry-coffee-art.js';
import { setText } from './localization.js';

const orderCountKey = 'kkagong-coffee-order-count';
const stampDuration = 1350;
const frameInterval = 1000 / 30;

function readOrderHistory() {
  try {
    const saved = JSON.parse(sessionStorage.getItem(orderCountKey));
    const previous = saved?.previous ?? saved;
    return {
      previous: Number.isSafeInteger(previous) && previous > 0 ? previous : 0,
      items: new Map(Object.entries(saved?.items ?? {}).filter(([drink, quantity]) =>
        validCoffee(drink) && Number.isSafeInteger(quantity) && quantity > 0))
    };
  } catch {}
  return { previous: 0, items: new Map() };
}

export function attachCoffeePreparation() {
  const panel = document.getElementById('coffee-preparation');
  const canvas = panel.querySelector('canvas');
  const ice = panel.querySelector('.coffee-preparation-ice');
  const status = panel.querySelector('.coffee-preparation-status');
  const stamp = document.getElementById('coffee-preparation-stamp');
  const history = document.getElementById('coffee-preparation-history');
  const drinkName = document.getElementById('coffee-preparation-drink');
  const orderCount = document.getElementById('coffee-preparation-count');
  const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
  const { items, previous } = readOrderHistory();
  let draw;
  let progress = 0;
  let iceFraction = 0;
  let lastFrame = -Infinity;
  let phase;
  let animationFrame = 0;
  let dismissTimer = 0;

  function paint(now = performance.now()) {
    draw ??= createEntryCoffeeArt(canvas, ice, { linearFill: true });
    lastFrame = now;
    if (reducedMotion.matches || progress === 1) draw(progress * 100, 0, 0, 1, iceFraction);
    else draw(progress * 100, now / 1000, progress > 0 ? .24 : 0, undefined, iceFraction);
  }

  function stopAnimation() {
    cancelAnimationFrame(animationFrame);
    animationFrame = 0;
    phase = undefined;
  }

  function animate(now) {
    animationFrame = 0;
    const fraction = Math.min(1, Math.max(0, (now - phase.at) / (phase.until - phase.at)));
    progress = Math.max(progress, phase.from + (phase.level - phase.from) * fraction);
    if (fraction === 1 || now - lastFrame >= frameInterval) paint(now);
    if (fraction < 1) animationFrame = requestAnimationFrame(animate);
  }

  function hide() {
    clearTimeout(dismissTimer);
    stopAnimation();
    panel.inert = true;
  }

  function renderHistory() {
    let total = previous;
    const rows = [];
    function append(label, quantity) {
      const row = document.createElement('li');
      const name = document.createElement('span');
      const count = document.createElement('span');
      setText(name, label);
      count.textContent = `×${quantity}`;
      row.append(name, count);
      rows.push(row);
    }
    for (const [drink, quantity] of items) {
      append(coffeeMenu[drink], quantity);
      total += quantity;
    }
    if (previous) append('메뉴 기록이 없는 주문', previous);
    history.replaceChildren(...rows);
    history.hidden = !rows.length;
    setText(orderCount, '{count}잔', { count: total });
  }

  panel.addEventListener('click', hide);
  ice.addEventListener('load', () => {
    draw = undefined;
    if (!panel.inert) paint();
  });

  return {
    show(drink) {
      clearTimeout(dismissTimer);
      stopAnimation();
      setText(drinkName, coffeeMenu[drink] ?? '');
      renderHistory();
      progress = iceFraction = 0;
      stamp.hidden = true;
      panel.removeAttribute('data-complete');
      setText(status, '커피를 만들고 있으니 잠시만 기다려주세요.');
      panel.inert = false;
      paint();
    },
    update(level, iceLevel, nextPhase) {
      if (panel.inert) return;
      progress = Math.max(progress, level);
      iceFraction = iceLevel;
      const now = performance.now();
      if (!reducedMotion.matches && nextPhase?.until > now && nextPhase.level > progress) {
        phase = { ...nextPhase, from: progress, at: now };
        if (!animationFrame) animationFrame = requestAnimationFrame(animate);
      } else {
        stopAnimation();
        if (level === 1 || now - lastFrame >= frameInterval) paint(now);
      }
    },
    complete(drink, { previouslyRecorded = false } = {}) {
      // Earlier versions recorded the order at submission. Keep that entry when it is already in this tab.
      if (validCoffee(drink) && !(previouslyRecorded && (items.has(drink) || previous > 0))) {
        items.set(drink, (items.get(drink) ?? 0) + 1);
        try { sessionStorage.setItem(orderCountKey, JSON.stringify({ previous, items: Object.fromEntries(items) })); } catch {}
      }
      if (panel.inert || !stamp.hidden) return;
      renderHistory();
      stopAnimation();
      if (progress < 1) {
        progress = 1;
        paint();
      }
      stamp.hidden = false;
      panel.setAttribute('data-complete', '');
      setText(status, '주문 완료');
      dismissTimer = setTimeout(hide, stampDuration);
    }
  };
}
