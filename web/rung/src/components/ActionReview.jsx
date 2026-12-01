import { useEffect, useRef, useState } from "react";

// This is a presentation confirmation; eligibility and settlement remain authoritative on chain.
export function ActionReview({ label, description, amount, busy, onConfirm, secondary = false, nextStep = "Continuing requests a wallet signature. The contract checks eligibility and determines the outcome.", confirmationLabel = "Continue to wallet" }) {
  const [open, setOpen] = useState(false);
  const trigger = useRef(null);
  const heading = useRef(null);
  const interacted = useRef(false);
  useEffect(() => {
    if (interacted.current) (open ? heading.current : trigger.current)?.focus();
  }, [open]);
  if (!open) return <button ref={trigger} type="button" className={secondary ? "secondary" : undefined} disabled={busy} onClick={() => { interacted.current = true; setOpen(true); }}>{label}</button>;
  return (
    <section className="action-review" aria-label={`Review ${label}`}>
      <strong ref={heading} tabIndex={-1}>Review: {label}</strong>
      <p>{description}</p>
      {amount && <p>Agreement amount: <strong>{amount}</strong></p>}
      <p>{nextStep}</p>
      <div className="actions">
        <button type="button" disabled={busy} onClick={() => { setOpen(false); onConfirm(); }}>{confirmationLabel}</button>
        <button type="button" className="secondary" disabled={busy} onClick={() => setOpen(false)}>Go back</button>
      </div>
    </section>
  );
}
