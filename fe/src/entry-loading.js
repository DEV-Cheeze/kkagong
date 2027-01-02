import { setText } from './localization.js';
import { createEntryCoffeeArt } from './entry-coffee-art.js';
import { seoulClock, seoulSolarDay, solarPosition } from './atmosphere.js';

const screen = document.getElementById('entry-loading');
const background = screen.querySelector('.entry-background');
const clouds = screen.querySelectorAll('.entry-cloud');
const tagline = screen.querySelector('.entry-tagline');
const cup = screen.querySelector('.entry-cup');
const logo = screen.querySelector('.entry-logo');
const percent = document.getElementById('entry-loading-percent');
const progress = document.getElementById('entry-loading-progress');
const status = document.getElementById('entry-loading-status');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const fillDuration = 520;
const fullCupPause = 180;
const settleDuration = 340;
const introducedControls = new WeakSet();
const scenery = {
  morning: { image: 'cafe.png', tagline: '나만의 작은 카페,' },
  afternoon: { image: 'cafe-afternoon.png', tagline: '오늘 하루도 고생했어요,' },
  night: { image: 'cafe-night.png', tagline: '나를 위한 시간,' }
};

let drawCoffee;
let target = 0;
let displayed = 0;
let fillFrom = 0;
let fillStarted = 0;
let coffeeFrame;
let pouring = false;
let completion;
let controlsReady = false;
let controlArrivalsEnd = 0;

function paint(value, time, rise, settling) {
  const waterline = drawCoffee(value, time, rise, settling);
  percent.style.top = `${waterline * 100}%`;
  displayed = value;
  const label = `${Math.floor(value)}%`;
  if (percent.textContent !== label) percent.textContent = label;
}

function animateCoffee() {
  if (coffeeFrame !== undefined) return;
  const start = performance.now();
  let last = -Infinity;
  function draw(now) {
    if (reducedMotion.matches) {
      coffeeFrame = undefined;
      paint(target, 0, 0, 1);
      return;
    }
    if (now - last >= 1000 / 30) {
      const elapsed = Math.max(0, Math.min(1, (now - fillStarted) / fillDuration));
      const pending = target - fillFrom;
      const value = elapsed === 1 ? target : fillFrom + pending * (1 - (1 - elapsed) ** 2);
      const rise = Math.min(1, pending / 25) * (1 - elapsed);
      let settling;
      if (completion && value === 100) {
        if (completion.fullAt === undefined) {
          completion.fullAt = now;
          setText(status, completion.message);
          completion.onFull();
        }
        settling = Math.min(1, (now - completion.fullAt) / settleDuration);
      }
      paint(value, (now - start) / 1000, rise, settling);
      if (settling === 1) {
        coffeeFrame = undefined;
        return;
      }
      last = now;
    }
    coffeeFrame = requestAnimationFrame(draw);
  }
  coffeeFrame = requestAnimationFrame(draw);
}

function pour() {
  fillFrom = displayed;
  fillStarted = performance.now();
  if (reducedMotion.matches || document.hidden) {
    fillFrom = target;
    paint(target, 0, 0);
  } else animateCoffee();
}

const canAnimate = () => !document.hidden && !reducedMotion.matches;

async function whileVisible(work) {
  if (!canAnimate()) return;
  const listeners = new AbortController();
  const { signal } = listeners;
  const skip = new Promise(resolve => {
    function skipIfNeeded() { if (!canAnimate()) resolve(); }
    document.addEventListener('visibilitychange', skipIfNeeded, { signal });
    reducedMotion.addEventListener('change', skipIfNeeded, { signal });
  });
  try { await Promise.race([work, skip]); }
  finally { listeners.abort(); }
}

function entryTime() {
  const previewTime = screen.dataset.previewTime;
  if (Object.hasOwn(scenery, previewTime)) return previewTime;
  const { minutes, day, dateStamp } = seoulClock();
  const cycle = seoulSolarDay(day, dateStamp);
  const { altitude } = solarPosition(minutes, cycle);
  if (altitude <= -6) return 'night';
  return minutes >= cycle.sunset ? 'afternoon' : 'morning';
}

const sceneryImage = name => new URL(`./assets/entry-loading/${name}`, import.meta.url);

function setScenery(time) {
  const scene = scenery[time];
  screen.dataset.time = time;
  background.src = sceneryImage(scene.image);
  setText(tagline, scene.tagline);
  if (time === 'night') return;
  for (const cloud of clouds) {
    const name = time === 'afternoon' ? 'cloud-afternoon.png' : `cloud-${cloud.dataset.cloud}.png`;
    cloud.src = sceneryImage(name);
  }
}

async function enter() {
  const time = entryTime();
  setScenery(time);
  // Decode the sprites together so the animation starts with every layer available.
  await Promise.allSettled(Array.from(screen.querySelectorAll('img[src]'), image => image.decode()));
  if (!background.naturalWidth && time !== 'morning') {
    setScenery('morning');
    await Promise.allSettled([background, ...clouds].map(image => image.decode()));
  }
  if (screen.hidden) return;

  drawCoffee = createEntryCoffeeArt(cup.querySelector('.entry-coffee'), cup.querySelector('.entry-ice-art'));
  paint(0, 0, 0);
  screen.classList.add('is-entering');
  const entrance = cup.getAnimations().find(animation => animation.animationName === 'entry-slide');
  if (entrance) await whileVisible(entrance.finished.catch(() => {}));
  if (screen.hidden) return;

  pouring = true;
  screen.classList.add('is-pouring');
  if (!reducedMotion.matches) animateCoffee();
  if (target > 0) pour();
}

const entrance = enter();

function playObjectExits() {
  const titleGroups = new Map();
  const propGroups = new Map();
  for (const animation of screen.getAnimations({ subtree: true })) {
    const name = animation.animationName;
    const groups = name === 'entry-brand-fade' ? titleGroups : propGroups;
    if (groups === propGroups && name !== 'entry-slide' && name !== 'entry-sway') continue;

    const { delay } = animation.effect.getTiming();
    if (!groups.has(delay)) groups.set(delay, []);
    groups.get(delay).push(animation);
  }

  // The title enters after the props. Within each phase, equal entrance delays
  // share an exit, and each group waits for the previous group to finish.
  const latestFirst = groups => [...groups.entries()].sort(([a], [b]) => b - a).map(([, animations]) => animations);
  const groups = [...latestFirst(titleGroups), ...latestFirst(propGroups)];
  const exits = [];
  let delay = 0;
  for (const group of groups) {
    const duration = group[0].animationName === 'entry-brand-fade' ? 140 : 240;
    for (const animation of group) {
      animation.effect.updateTiming({ direction: 'reverse', delay, duration });
      animation.currentTime = 0;
      animation.play();
      exits.push(animation.finished);
    }
    delay += duration;
  }
  return Promise.allSettled(exits);
}

function playControlArrivals(stage, startDelay) {
  const now = performance.now();
  let delay = Math.max(startDelay, controlArrivalsEnd - now);
  const buttons = [...stage.querySelectorAll([
    '#space-switcher[data-visible]', '#room-settings > button', '#camera-controls > button',
    '#room-settings > :is(.task-anchor, .notice-anchor, .bulletin-anchor)'
  ].join(', '))].filter(element => !introducedControls.has(element))
    .map(element => ({ element, box: element.getBoundingClientRect() }))
    .sort((a, b) => a.box.top - b.box.top || a.box.left - b.box.left);
  const roomStatus = stage.querySelector('#room-status');
  const online = stage.querySelector('#room-online-group');
  const timer = stage.querySelector('#timer-stack');
  const animations = [];
  const slide = [
    { opacity: 0, visibility: 'hidden', translate: '0 -22px' },
    { opacity: 1, visibility: 'visible', translate: '0 0' }
  ];
  const pop = [
    { opacity: 0, visibility: 'hidden', scale: '.84', translate: '0 5px' },
    { opacity: 1, visibility: 'visible', scale: '1.045', translate: '0 0', offset: .68 },
    { opacity: 1, visibility: 'visible', scale: '1', translate: '0 0' }
  ];

  function add(element, keyframes, duration) {
    if (!element?.getClientRects().length || introducedControls.has(element)) return false;
    introducedControls.add(element);
    if (canAnimate()) {
      animations.push(element.animate(keyframes, { duration, delay, easing: 'cubic-bezier(.16,1,.3,1)', fill: 'backwards' }));
      controlArrivalsEnd = Math.max(controlArrivalsEnd, now + delay + duration);
    }
    return true;
  }

  for (const { element } of buttons) if (add(element, slide, 270)) delay += 55;
  if (animations.length) delay += 235;
  if (add(roomStatus, pop, 200)) {
    if (online?.getClientRects().length) introducedControls.add(online);
    delay += 220;
  } else if (add(online, pop, 200)) delay += 220;
  add(timer, pop, 240);
  return animations;
}

function showNewControls(stage) {
  if (!controlsReady) return;
  const animations = playControlArrivals(stage, 0);
  if (animations.length) return whileVisible(Promise.allSettled(animations.map(animation => animation.finished)));
}

function dismiss() {
  cancelAnimationFrame(coffeeFrame);
  screen.hidden = true;
  screen.classList.remove('is-revealing');
}

export const entryLoading = {
  update(value, message) {
    setText(status, message);
    if (value <= target) return;
    target = value;
    progress.value = value;
    if (pouring) pour();
  },

  async finish(message) {
    await whileVisible(entrance);
    if (!canAnimate()) return;

    const full = new Promise(resolve => {
      completion = { message, onFull: resolve };
      target = 100;
      progress.value = target;
      pour();
    });
    await whileVisible(full);
    if (!canAnimate()) return;

    const reveal = logo.getAnimations().find(animation => animation.animationName === 'entry-brand-fade');
    await whileVisible(Promise.allSettled([
      new Promise(resolve => setTimeout(resolve, fullCupPause)),
      reveal?.finished
    ]));
    if (!canAnimate()) return;

    await whileVisible(playObjectExits());
    if (!canAnimate()) return;

    screen.classList.add('is-revealing');
    const transition = screen.getAnimations().find(animation => animation.animationName === 'entry-background-out');
    if (transition) await whileVisible(transition.finished.catch(() => {}));
  },

  async showStage(stage) {
    const animations = playControlArrivals(stage, 130);
    for (const { effect } of animations) effect.target.setAttribute('data-entry-arriving', '');
    stage.classList.toggle('is-introducing-ui', animations.length > 0);
    dismiss();
    try {
      if (animations.length) await whileVisible(Promise.allSettled(animations.map(animation => animation.finished)));
    } finally {
      for (const animation of animations) {
        animation.effect.target.removeAttribute('data-entry-arriving');
        animation.cancel();
      }
      stage.classList.remove('is-introducing-ui');
      stage.inert = false;
      controlsReady = true;
      controlArrivalsEnd = 0;
    }
    // A seat confirmation can make the remaining controls available during the transition.
    await showNewControls(stage);
  },

  showNewControls,
  dismiss
};
