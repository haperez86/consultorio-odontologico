/** Whitespace at the ends and line-break style are not edits: the server trims and the browser normalizes them. */
function norm(value: unknown): string {
  return String(value ?? '').replace(/\r\n/g, '\n').trim();
}

/** Whether a form still says what it said when it was opened or last saved. */
export function sameValues(now: Record<string, unknown>, before: Record<string, unknown>): boolean {
  return Object.keys(before).every((key) => norm(now[key]) === norm(before[key]));
}
