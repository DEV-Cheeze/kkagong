export const fullCupMs = 25 * 60_000;

export function remainingCoffee(sample, now) {
  const spent = Math.max(0, Math.min(now, sample.until) - sample.since);
  return Math.max(0, sample.ms - spent);
}
