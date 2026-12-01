const UNITS = { days: 86400n, hours: 3600n, minutes: 60n, seconds: 1n };
const MAX_U64 = (1n << 64n) - 1n;

export function durationSeconds(value, unit, label = 'Window') {
  if (!/^\d+$/.test(String(value)) || !Object.hasOwn(UNITS, unit))
    throw new Error(`${label} must be a positive whole number.`);
  const seconds = BigInt(value) * UNITS[unit];
  if (seconds <= 0n || seconds > MAX_U64)
    throw new Error(`${label} must be a positive duration within the contract limit.`);
  return String(seconds);
}

export function formatDuration(value) {
  if (value == null || !/^\d+$/.test(String(value))) return 'Unavailable';
  let seconds = BigInt(value);
  if (seconds === 0n) return '0 seconds';
  const parts = [];
  for (const [unit, size] of Object.entries(UNITS)) {
    const count = seconds / size;
    seconds %= size;
    if (count) parts.push(`${count} ${count === 1n ? unit.slice(0, -1) : unit}`);
  }
  return parts.join(' ');
}

export function durationInput(value) {
  if (value == null || !/^\d+$/.test(String(value)) || BigInt(value) === 0n) return null;
  const seconds = BigInt(value);
  for (const [unit, size] of Object.entries(UNITS)) {
    if (seconds % size === 0n) return { value: String(seconds / size), unit };
  }
  return null;
}
