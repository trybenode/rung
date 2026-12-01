const match = (value) => value === true ? "Match" : value === false ? "Does not match" : "Unavailable";

export default function IdentityReview({ detail }) {
  const profile = detail.profile || {};
  const comparison = detail.comparison || {};
  return (
    <section className="identity-review" aria-labelledby="identity-case-heading">
      <h4 id="identity-case-heading">Review details</h4>
      <p>Comparison is advisory and does not verify the issuer or establish liveness. Review the source document before deciding.</p>
      <dl className="detail-list">
        <div><dt>Case ID</dt><dd>{detail.id || "Unavailable"}</dd></div>
        <div><dt>Wallet</dt><dd><code>{detail.wallet || "Unavailable"}</code></dd></div>
        <div><dt>Issuing country</dt><dd>{detail.country || "Unavailable"}</dd></div>
        <div><dt>Document type</dt><dd>{detail.type === "national_id" ? "National ID" : detail.type === "passport" ? "Passport" : detail.type || "Unavailable"}</dd></div>
        <div><dt>Profile name</dt><dd>{profile.fullName || "Unavailable"}</dd></div>
        <div><dt>Date of birth</dt><dd>{profile.dateOfBirth || "Unavailable"}</dd></div>
        <div><dt>Name comparison</dt><dd>{match(comparison.nameMatch)}</dd></div>
        <div><dt>Date of birth comparison</dt><dd>{match(comparison.dateOfBirthMatch)}</dd></div>
        <div><dt>Document number comparison</dt><dd>{match(comparison.documentNumberMatch)}</dd></div>
      </dl>
    </section>
  );
}
