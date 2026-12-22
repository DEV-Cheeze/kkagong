import { t } from './localization.js';

// Tiles in the original 4 × 2 sprite sheet, in reading order.
const tiers = [
  [1, '깨달음'],
  [5, '꾸준함'],
  [10, '성실함'],
  [20, '노련함'],
  [35, '몰입'],
  [55, '몰두'],
  [80, '탁월'],
  [120, '성취']
];

export function paintFocusBadge(badge, elapsed) {
  const index = tiers.findLastIndex(([hours]) => elapsed >= hours * 3_600_000);
  badge.hidden = index < 0;
  if (badge.hidden) {
    badge.removeAttribute('aria-label');
    badge.removeAttribute('data-tooltip');
    return;
  }

  const [, title] = tiers[index];
  const label = t(title);
  const column = (index % 4) * 100 / 3;
  const row = Math.floor(index / 4) * 100;
  badge.style.backgroundPosition = `${column}% ${row}%`;
  badge.toggleAttribute('data-tooltip-badge', true);
  if (badge.getAttribute('aria-label') !== label) badge.setAttribute('aria-label', label);
  if (badge.dataset.tooltip !== label) badge.dataset.tooltip = label;
}
