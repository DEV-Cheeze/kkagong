import { t } from './localization.js';

const tiers = [2, 3, 4, 5, 7];
const recordedDayMs = 1000;

export function countFocusStreak(today, elapsedForDay) {
  const lastDay = elapsedForDay(today) >= recordedDayMs ? today : today - 1;
  let days = 0;
  while (days < tiers.at(-1) && elapsedForDay(lastDay - days) >= recordedDayMs) days++;
  return days;
}

export function paintStreakBadge(badge, days = 0) {
  const tier = tiers.findLastIndex(required => days >= required);
  badge.hidden = tier < 0;
  if (badge.hidden) {
    delete badge.dataset.streakTier;
    badge.removeAttribute('aria-label');
    badge.removeAttribute('data-tooltip');
    return;
  }
  const level = String(tier + 1);
  if (badge.dataset.streakTier !== level) {
    badge.dataset.streakTier = level;
    badge.style.backgroundPosition = `${tier * 100 / (tiers.length - 1)}% 0`;
  }
  const label = t('스트릭 {level}단계', { level });
  if (badge.getAttribute('aria-label') !== label) badge.setAttribute('aria-label', label);
  if (badge.dataset.tooltip !== label) badge.dataset.tooltip = label;
}
