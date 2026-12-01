export default function PublicIntro({ busy, onConnect }) {
  return (
    <div className="public-intro">
      <section className="welcome" aria-labelledby="welcome-title">
        <div className="welcome-copy">
          <span className="eyebrow">CLEAR TERMS. SHARED CONFIDENCE.</span>
          <h2 id="welcome-title">A clearer way to work <em>and get paid.</em></h2>
          <p>Rung helps clients and freelancers agree on milestones, fund the work, and follow each step on Stellar.</p>
          <div className="intro-actions"><button disabled={busy} onClick={onConnect}>Connect your wallet</button><a href="#how-it-works">See how it works</a></div>
          <p className="intro-note">Testnet preview · Test funds and synthetic evidence only</p>
        </div>
        <aside className="intro-agreement" aria-label="How an agreement works">
          <span className="eyebrow">THE AGREEMENT</span>
          <div><strong>01</strong><p><b>Agree</b><span>Set the work, milestones, and review terms together.</span></p></div>
          <div><strong>02</strong><p><b>Fund</b><span>The full project amount is locked in the contract.</span></p></div>
          <div><strong>03</strong><p><b>Complete</b><span>Review each milestone and follow its payment status.</span></p></div>
        </aside>
      </section>
      <section id="how-it-works" className="public-explainer" aria-labelledby="how-title">
        <div><span className="eyebrow">HOW IT WORKS</span><h2 id="how-title">An agreement both sides can follow.</h2></div>
        <div><p>Clients define and fund milestones. Freelancers submit work for review. Contract terms determine what happens when work is approved, disputed, or a review window ends.</p><p>If there is a dispute, both parties can submit evidence. An agent may advise; an authorized human makes the decision.</p></div>
      </section>
      <section className="public-faq" aria-labelledby="faq-title">
        <span className="eyebrow">BEFORE YOU BEGIN</span><h2 id="faq-title">Good to know</h2>
        <details><summary>What do I need to get started?</summary><p>A Freighter wallet connected to Stellar testnet and test funds. Both parties need different wallet addresses.</p></details>
        <details><summary>Is this using real money?</summary><p>No. This is a testnet preview. Use test funds and synthetic information only.</p></details>
        <details><summary>What happens if there is a dispute?</summary><p>The milestone is disputed, both parties can add evidence, and an authorized human reviewer can record a decision. Any agent recommendation is advisory.</p></details>
      </section>
    </div>
  );
}
