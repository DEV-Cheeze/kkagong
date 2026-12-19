export function calendarWeekday(date) {
  return new Date(date + 'T00:00:00Z').getUTCDay();
}

export function daysInMonth(month) {
  const end = new Date(month + '-01T00:00:00Z');
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  return end.getUTCDate();
}

export function moveMonth(date, direction) {
  const [year, month, day] = date.split('-').map(Number);
  const index = year * 12 + month - 1 + direction;
  if (index < 12 || index >= 120_000) return '';
  const next = String(Math.floor(index / 12)).padStart(4, '0') + '-' + String(index % 12 + 1).padStart(2, '0');
  return next + '-' + String(Math.min(day, daysInMonth(next))).padStart(2, '0');
}
