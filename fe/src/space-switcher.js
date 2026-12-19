import { setText } from './localization.js';
const names = { cafe: '카페', 'my-room': '마이룸' };

export function attachSpaceSwitcher({ onSwitch, canvas }) {
  const bar = document.getElementById('space-switcher');
  const previous = document.getElementById('space-previous');
  const next = document.getElementById('space-next');
  const name = document.getElementById('space-name');
  const labels = Object.fromEntries([...bar.querySelectorAll('.space-name')].map(label => [label.dataset.name, label]));
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');
  let visible = false;
  let slides = [];

  previous.addEventListener('click', () => onSwitch('cafe'));
  next.addEventListener('click', () => onSwitch('my-room'));

  function slideNames(from, to) {
    for (const slide of slides) slide.cancel();
    slides = [];
    if (!visible || reducedMotion.matches || !labels[from]?.animate) return;
    const enteringSide = to === 'my-room' ? 100 : -100;
    const enter = 'translateX(' + enteringSide + '%)';
    const exit = 'translateX(' + -enteringSide + '%)';
    const timing = { duration: 310, easing: 'cubic-bezier(.25,.72,.3,1)' };
    slides = [
      labels[from].animate([
        { transform: 'none', opacity: 1 },
        { transform: exit, opacity: 0 }
      ], timing),
      labels[to].animate([
        { transform: enter, opacity: 0 },
        { transform: 'none', opacity: 1 }
      ], timing)
    ];
  }

  return {
    headroom() { return bar.offsetTop + bar.offsetHeight + 14; },
    setSpace(space) {
      const from = bar.dataset.space;
      if (from === space) return;
      const active = document.activeElement;
      bar.dataset.space = space;
      setText(name, names[space]);
      slideNames(from, space);
      previous.hidden = previous.disabled = space === 'cafe';
      next.hidden = next.disabled = space === 'my-room';
      if (visible && active === previous && previous.disabled) next.focus({ preventScroll: true });
      else if (visible && active === next && next.disabled) previous.focus({ preventScroll: true });
    },
    setGap(gap) {
      const fits = gap !== null && gap >= bar.offsetTop + bar.offsetHeight + (visible ? 3 : 6);
      if (fits === visible) return;
      visible = fits;
      if (!fits && bar.contains(document.activeElement)) canvas.focus({ preventScroll: true });
      bar.inert = !fits;
      bar.toggleAttribute('data-visible', fits);
    }
  };
}
