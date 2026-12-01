import { formatDuration } from "../lib/duration.mjs";

export function DurationField({ name, label, description, value, onChange, unit, onUnitChange, defaultValue }) {
  return (
    <div className="duration-field">
      <label htmlFor={`duration-${name}`}>{label}</label>
      <div className="duration-input">
        <input id={`duration-${name}`} name={name} type="number" min="1" step="1" required
          {...(onChange ? { value, onChange } : { defaultValue })} />
        <select name={`${name}Unit`} aria-label={`${label} unit`}
          {...(onUnitChange ? { value: unit, onChange: onUnitChange } : { defaultValue: "days" })}>
          <option value="days">Days</option>
          <option value="hours">Hours</option>
          <option value="minutes">Minutes</option>
          <option value="seconds">Seconds</option>
        </select>
      </div>
      <small>{description}</small>
    </div>
  );
}

export function WindowSummary({ terms }) {
  if (!terms) return null;
  return (
    <div className="window-summary" aria-label="Agreement time windows">
      {[
        ["Review", terms.reviewWindow],
        ["Evidence", terms.disputeWindow],
        ["Arbiter", terms.arbiterWindow],
        ["Inactivity", terms.inactivityWindow],
      ].map(([label, duration]) => (
        <div key={label}><span>{label} window</span><strong>{formatDuration(duration)}</strong></div>
      ))}
    </div>
  );
}

