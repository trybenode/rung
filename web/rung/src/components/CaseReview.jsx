const short = (value) => value ? `${value.slice(0, 6)}…${value.slice(-6)}` : "—";

export function RecommendationCard({ recommendation, evidence }) {
  const labels = {
    toFreelancer: "Release to freelancer",
    toClient: "Return to client",
    split: "Split the funds",
  };
  const confidence = Math.round(recommendation.confidence * 100);
  const cited = recommendation.citedEvidence || [];
  const flags = recommendation.flags || [];
  const split = recommendation.splitBpsToFreelancer;
  return (
    <section className="recommendation" aria-labelledby="recommendation-title">
      <div className="recommendation-header">
        <div>
          <span className="recommendation-kicker">AGENT RECOMMENDATION</span>
          <h3 id="recommendation-title">{labels[recommendation.recommendation] || "Recommendation"}</h3>
          <p>Advisory only · A human reviewer makes the final decision. This recommendation cannot authorize payment.</p>
        </div>
        <div className="recommendation-confidence">
          <strong>{confidence}%</strong>
          <span>model confidence</span>
        </div>
      </div>
      {recommendation.recommendation === "split" && split != null && (
        <div className="recommendation-split">
          <span>Freelancer <strong>{split / 100}%</strong></span>
          <span>Client <strong>{(10000 - split) / 100}%</strong></span>
        </div>
      )}
      <div className="recommendation-body">
        <div className="recommendation-reasoning">
          <h4>Reasoning</h4>
          <p>{recommendation.reasoning}</p>
        </div>
        <div className="recommendation-details">
          <div>
            <h4>Cited evidence <span>{cited.length}</span></h4>
            {cited.length ? <ul>{cited.map((hash, i) => {
              const position = evidence.findIndex((item) => item.hash === hash);
              return <li key={`${hash}-${i}`}><span>{position >= 0 ? `Evidence ${position + 1}` : "Evidence"}</span><code title={hash}>{short(hash)}</code></li>;
            })}</ul> : <p>No evidence cited.</p>}
          </div>
          <div>
            <h4>Review notes <span>{flags.length}</span></h4>
            {flags.length ? <ul className="recommendation-flags">{flags.map((flag, i) => <li key={`${flag}-${i}`}>{flag}</li>)}</ul> : <p>No issues flagged.</p>}
          </div>
        </div>
      </div>
    </section>
  );
}


export function CaseRecords({ statements, evidence, onDownload, busy }) {
  return (
    <div className="case-records">
      <section aria-labelledby="case-statements-title">
        <h3 id="case-statements-title">Statements</h3>
        {statements.length ? statements.map((item, index) => (
          <article className="case-record" key={`${item.author}-${index}`}>
            <strong title={item.author}>{short(item.author)}</strong>
            <p>{item.text}</p>
          </article>
        )) : <p className="case-empty">No statements have been provided.</p>}
      </section>
      <section aria-labelledby="case-evidence-title">
        <h3 id="case-evidence-title">Evidence</h3>
        <p className="case-help">A fingerprint identifies the uploaded file. Anchored means its fingerprint appears on chain.</p>
        {evidence.length ? evidence.map((item, index) => (
          <article className="case-record" key={item.id}>
            <div className="case-record-heading"><strong>Evidence {index + 1}</strong><span>{item.onChain ? "Anchored on chain" : "Not anchored on chain"}</span></div>
            <span className="case-help">SHA-256 fingerprint</span>
            <code className="case-fingerprint">{item.hash}</code>
            {item.owner && <p className="case-help">Submitted by <code>{item.owner}</code></p>}
            <button type="button" className="text-button" disabled={busy} onClick={() => onDownload(item)}>Download evidence {index + 1}</button>
          </article>
        )) : <p className="case-empty">No evidence files are available.</p>}
      </section>
    </div>
  );
}
