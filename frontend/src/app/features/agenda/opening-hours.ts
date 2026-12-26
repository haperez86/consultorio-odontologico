/** One opening range of a weekday (ISO, 1 = Monday), with clinic-local times as `HH:mm`. */
export interface OpeningRange {
  weekday: number;
  opensAt: string;
  closesAt: string;
}

export interface OpeningHours {
  ranges: OpeningRange[];
}

const minutes = (time: string): number => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));

/**
 * True when the appointment does not fit inside one opening range of its day. With no hours configured, or while the
 * date or time are still empty, nothing is outside. `date` and `time` are already in the clinic's zone.
 */
export function isOutsideHours(ranges: readonly OpeningRange[], date: string, time: string, duration: number | null): boolean {
  if (ranges.length === 0 || !date || !time) return false;
  const day = new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
  const start = minutes(time);
  const end = start + (duration ?? 0);
  return !ranges.some((r) => r.weekday === day && minutes(r.opensAt) <= start && end <= minutes(r.closesAt) && start < minutes(r.closesAt));
}
