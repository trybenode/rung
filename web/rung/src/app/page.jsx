"use client";

import { useRef, useState } from "react";
import PublicIntro from "../components/PublicIntro";
import { DurationField, WindowSummary } from "../components/TimeWindows";
import {
  address as scAddress,
  amounts,
  connectWallet,
  hash as scHash,
  id as scId,
  invoke,
  signChallenge,
  terms,
} from "../lib/stellar";
import { apiUrl, request, post } from "../lib/api.mjs";
import { durationInput, durationSeconds, formatDuration } from "../lib/duration.mjs";
import { APPROVED_TOKENS, configuredToken, validArbiter, parseTokenAmount, formatTokenAmount, sumTokenAmounts } from "../lib/tokens.mjs";

const TOKEN = process.env.NEXT_PUBLIC_TOKEN_CONTRACT_ID || "";
const ARBITER = process.env.NEXT_PUBLIC_ARBITER_ADDRESS || "";
const TIME_GATED_ACTIONS = new Set([
  "claim_after_window",
  "raise_dispute",
  "add_evidence",
  "arbiter_timeout",
  "reclaim_inactive",
]);
const TERMINAL_MILESTONE_STATUSES = new Set(["Released", "Refunded", "Split"]);

// Claims control presentation only; the backend independently enforces every permission.
const scopesIn = (token) => {
  try {
    const payload = token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
    return String(JSON.parse(atob(payload)).scope || "").split(" ");
  } catch {
    return [];
  }
};
const short = (value) =>
  value ? `${value.slice(0, 6)}…${value.slice(-6)}` : "—";
const decisionStatusLabel = (status) =>
  ({
    RECORDED_NOT_SUBMITTED: "Recorded, awaiting submission",
    PREPARING: "Preparing settlement",
    PREPARED: "Prepared, awaiting submission",
    PENDING: "Submitted, awaiting confirmation",
    UNKNOWN: "Submission outcome unknown; status check required",
    CONFIRMED: "Confirmed on chain",
    FAILED: "Settlement failed",
  })[status] || status;
const contractStatusLabel = (status) => ({
  AwaitingAcceptance: "Awaiting acceptance", Active: "Active", Completed: "Completed",
  Cancelled: "Cancelled", Pending: "Not submitted", Submitted: "Awaiting review",
  Disputed: "In dispute", Released: "Released", Refunded: "Refunded", Split: "Split",
})[status] || status;

const discoveryStatus = (state) => ({
  UNINITIALIZED: "Job discovery has not started yet. Open a job by ID while the index is being set up.",
  CATCHING_UP: "Job discovery is syncing. Some jobs may not appear yet; you can open a job by ID.",
  GAP: "Job discovery has incomplete history. Some jobs may be missing; open a job by ID.",
  CURRENT: "Job discovery is up to date with its most recent sync.",
})[state] || "Job discovery status is unavailable. You can open a job by ID.";

function RecommendationCard({ recommendation, evidence }) {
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
          <p>Advisory only · A human reviewer makes the final decision</p>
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

export default function Home() {
  const [wallet, setWallet] = useState("");
  const [token, setToken] = useState("");
  const [screen, setScreen] = useState("jobs");
  const [busy, setBusy] = useState(false);
  const busyRef = useRef(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");
  const [jobId, setJobId] = useState("");
  const [job, setJob] = useState(null);
  const [arbiterDecisions, setArbiterDecisions] = useState({});
  const [myJobs, setMyJobs] = useState(null);
  const [metadata, setMetadata] = useState(null);
  const [evidence, setEvidence] = useState({});
  const [queue, setQueue] = useState(null);
  const [detail, setDetail] = useState(null);
  const [decision, setDecision] = useState(null);
  const [decisionError, setDecisionError] = useState("");
  const [settlement, setSettlement] = useState(null);
  const [identity, setIdentity] = useState(null);
  const [identityCase, setIdentityCase] = useState("");
  const [reviews, setReviews] = useState(null);
  const [identityDetail, setIdentityDetail] = useState(null);
  const [pendingMetadata, setPendingMetadata] = useState(null);
  const [profile, setProfile] = useState(null);
  const [reputation, setReputation] = useState(null);
  const [freelancerAddress, setFreelancerAddress] = useState("");
  const [selectedToken, setSelectedToken] = useState(TOKEN);
  const [tokenSearch, setTokenSearch] = useState("");
  const [milestoneInput, setMilestoneInput] = useState("");
  const [jobPreview, setJobPreview] = useState(null);
  const [reviewWindow, setReviewWindow] = useState("7");
  const [reviewUnit, setReviewUnit] = useState("days");
  const createForm = useRef(null);
  const [tierHint, setTierHint] = useState("");
  const scopes = scopesIn(token);
  const canReview = scopes.includes("rung.arbiter");
  const canAdmin = scopes.includes("rung.admin");
  const canReviewIdentity = scopes.includes("rung.identity_review");

  async function run(action) {
    if (busyRef.current) return;
    busyRef.current = true;
    setError("");
    setMessage("");
    setBusy(true);
    try {
      await action();
    } catch (e) {
      if (e.message === "The wallet account changed. Reconnect before continuing.") disconnect();
      setMessage("");
      setError(e.message || "Something went wrong.");
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  }
  async function connect() {
    setMessage("Opening Freighter. Unlock your wallet and approve the connection if prompted.");
    const account = await connectWallet();
    setMessage("Connecting to the backend for a sign-in challenge…");
    const challenge = await request(
      "/auth/challenge",
      null,
      { ...post({ address: account }), timeoutMs: 10000 },
    );
    setMessage("Approve the sign-in message in Freighter.");
    const signature = await signChallenge(challenge.message, account);
    setMessage("Completing sign-in…");
    const result = await request(
      "/auth/verify",
      null,
      { ...post({
        challengeId: challenge.challengeId,
        address: account,
        message: challenge.message,
        signature,
      }), timeoutMs: 10000 },
    );
    setWallet(account);
    setToken(result.accessToken);
    setMessage("Wallet connected to testnet.");
  }
  function disconnect() {
    setWallet("");
    setToken("");
    setJobId("");
    setJob(null);
    setArbiterDecisions({});
    setMyJobs(null);
    setMetadata(null);
    setEvidence({});
    setDetail(null);
    setIdentity(null);
    setReviews(null);
    setIdentityDetail(null);
    setQueue(null);
    setDecision(null);
    setDecisionError("");
    setSettlement(null);
    setPendingMetadata(null);
    setJobPreview(null);
    setProfile(null);
    setReputation(null);
    setFreelancerAddress("");
    setTierHint("");
    setTokenSearch("");
    setSelectedToken(TOKEN);
    setMilestoneInput("");
    setReviewWindow("7");
    setReviewUnit("days");
    setScreen("jobs");
    setMessage("Wallet disconnected.");
  }
  async function loadJob(value = jobId) {
    if (!/^\d+$/.test(String(value)) || BigInt(value) > 4294967295n)
      throw new Error("Enter a valid job ID.");
    const chain = await request(`/jobs/${value}/chain`, token);
    setJob(chain);
    setJobId(String(value));
    if (wallet === chain.client || wallet === chain.freelancer) {
      const decisions = await request(`/jobs/${value}/decisions`, token);
      setArbiterDecisions(Object.fromEntries(decisions.map((item) => [item.milestoneIndex, item])));
    } else {
      setArbiterDecisions({});
    }
    setDetail(null);
    setDecision(null);
    setDecisionError("");
    setSettlement(null);
    try {
      setMetadata(await request(`/jobs/${value}`, token));
    } catch (failure) {
      if (failure.status !== 404) throw failure;
      setMetadata(null);
    }
    setMessage("Contract state loaded.");
  }
  async function createJob(event) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const approvedDefault = configuredToken(TOKEN);
    const paymentToken = APPROVED_TOKENS.find((item) => item.address === selectedToken && item.network === 'testnet');
    if (!approvedDefault || !paymentToken || !validArbiter(ARBITER))
      throw new Error('Payment or arbiter configuration is unavailable. Please contact support.');
    if (wallet === ARBITER || String(data.get('freelancer')).trim() === ARBITER || String(data.get('freelancer')).trim() === wallet)
      throw new Error('The client, freelancer, and arbiter must be different wallets.');
    const rows = String(data.get("milestones"))
      .split("\n")
      .map((line) => line.trim())
      .filter(Boolean)
      .map((line) => {
        const [amount, title, ...criteria] = line
          .split("|")
          .map((item) => item.trim());
        if (!title || !criteria.join("|").trim())
          throw new Error(
            "Each milestone needs amount | title | acceptance criteria.",
          );
        return {
          amount: parseTokenAmount(amount, paymentToken.decimals, "Milestone amount"),
          title,
          acceptanceCriteria: criteria.join("|"),
        };
      });
    if (!rows.length || rows.length > 100)
      throw new Error("Add between 1 and 100 milestones.");
    sumTokenAmounts(rows.map((row) => row.amount));
    const contractTerms = {
      review_window: durationSeconds(data.get("review"), data.get("reviewUnit"), "Review window"),
      dispute_window: durationSeconds(data.get("dispute"), data.get("disputeUnit"), "Evidence window"),
      arbiter_window: durationSeconds(data.get("arbiterWindow"), data.get("arbiterWindowUnit"), "Arbiter window"),
      inactivity_window: durationSeconds(data.get("inactivity"), data.get("inactivityUnit"), "Inactivity window"),
      arbiter_fee: String(parseTokenAmount(data.get("fee"), paymentToken.decimals, "Arbiter fee", true)),
    };
    if (
      !/^\d+$/.test(contractTerms.arbiter_fee) ||
      rows.some(
        (row) => BigInt(contractTerms.arbiter_fee) >= BigInt(row.amount),
      )
    )
      throw new Error(
        "Arbiter fee must be non-negative and less than each milestone.",
      );
    const draft = {
      title: String(data.get("title")),
      description: String(data.get("description")),
      milestones: rows.map(({ title, acceptanceCriteria }) => ({
        title,
        acceptanceCriteria,
      })),
    };
    setJobPreview({ rows, contractTerms, draft, paymentToken, freelancer: String(data.get("freelancer")), total: sumTokenAmounts(rows.map((row) => row.amount)) });
  }
  async function confirmCreateJob() {
    if (!jobPreview) return;
    const { rows, contractTerms, draft, paymentToken, freelancer } = jobPreview;
    const result = await invoke(
      wallet,
      "create_job",
      [
        scAddress(wallet),
        scAddress(freelancer),
        scAddress(ARBITER),
        scAddress(paymentToken.address),
        amounts(rows.map((row) => String(row.amount))),
        terms(contractTerms),
      ],
      setMessage,
    );
    if (result.value === null || !/^\d+$/.test(String(result.value)))
      throw new Error(
        `Job transaction ${result.hash} confirmed, but its job ID could not be decoded. Recover it from the contract before retrying.`,
      );
    const saved = { ...draft, onChainJobId: Number(result.value) };
    setPendingMetadata(saved);
    setJobId(String(result.value));
    await request("/jobs", token, post(saved));
    setPendingMetadata(null);
    setJobPreview(null);
    resetCreateForm();
    await loadJob(String(result.value));
    setMessage(`Job ${result.value} funded and metadata saved.`);
  }
  async function recoverMetadata(event) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const milestones = String(data.get("milestones"))
      .split("\n")
      .map((line) => line.trim())
      .filter(Boolean)
      .map((line) => {
        const [title, ...criteria] = line.split("|").map((item) => item.trim());
        if (!title || !criteria.join("|"))
          throw new Error("Each milestone needs title | acceptance criteria.");
        return { title, acceptanceCriteria: criteria.join("|") };
      });
    if (milestones.length !== job.milestones.length)
      throw new Error("Metadata must match the number of on-chain milestones.");
    await request(
      "/jobs",
      token,
      post({
        onChainJobId: Number(jobId),
        title: String(data.get("title")),
        description: String(data.get("description")),
        milestones,
      }),
    );
    await loadJob();
    setMessage("Job metadata saved.");
  }
  async function saveMetadata() {
    await request("/jobs", token, post(pendingMetadata));
    setPendingMetadata(null);
    resetCreateForm();
    await loadJob(String(pendingMetadata.onChainJobId));
    setMessage("Job metadata saved.");
  }
  function resetCreateForm() {
    createForm.current?.reset();
    setFreelancerAddress("");
    setSelectedToken(TOKEN);
    setTokenSearch("");
    setMilestoneInput("");
    setJobPreview(null);
    setReviewWindow("7");
    setReviewUnit("days");
    setTierHint("");
  }
  async function checkTimedAction(method, index) {
    if (!TIME_GATED_ACTIONS.has(method)) return;
    await request(
      `/jobs/${jobId}/action-check`,
      token,
      post(index === null ? { action: method } : { action: method, index }),
    );
  }
  async function action(method, index, extra = []) {
    await checkTimedAction(method, index);
    const args = [
      scId(jobId),
      ...(index === null ? [] : [scId(index)]),
      ...extra,
    ];
    const result = await invoke(wallet, method, args, setMessage);
    await loadJob();
    setMessage(`Confirmed ${method}: ${result.hash}`);
  }
  async function upload(index, file) {
    if (!file || !file.size) throw new Error("Choose an evidence file first.");
    const data = new FormData();
    data.set("file", file);
    const result = await request(
      `/jobs/${jobId}/milestones/${index}/evidence`,
      token,
      { method: "POST", body: data },
    );
    setEvidence((old) => ({ ...old, [index]: result.sha256Hex }));
    return result.sha256Hex;
  }
  async function evidenceAction(event, index, method) {
    event.preventDefault();
    const form = event.currentTarget;
    const file = new FormData(form).get("file");
    await checkTimedAction(method, index);
    const digest = await upload(index, file);
    setMessage(`Evidence uploaded: ${digest}. Awaiting wallet signature…`);
    await action(
      method,
      index,
      method === "add_evidence"
        ? [scAddress(wallet), scHash(digest)]
        : [scHash(digest)],
    );
    form.reset();
    setEvidence((old) => { const next = { ...old }; delete next[index]; return next; });
  }
  async function statement(event, index) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    await request(
      `/disputes/${jobId}/${index}/statement`,
      token,
      post({ statement: data.get("statement") }),
    );
    form.reset();
    setMessage("Statement saved.");
  }
  async function loadQueue() {
    setQueue(await request("/support/disputes", token));
    setMessage("Dispute queue loaded.");
  }
  async function loadDetail(id, index) {
    setJobId(String(id));
    setDetail(await request(`/support/disputes/${id}/${index}`, token));
    setDecision(null);
    setDecisionError("");
    setSettlement(null);
    setScreen("support");
  }
  async function decide(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const ruling = String(data.get("ruling"));
    const body = {
      ruling,
      splitBpsToFreelancer:
        ruling === "Split" ? Number(data.get("split")) : null,
      reason: String(data.get("reason")),
    };
    setDecisionError("");
    try {
      setDecision(await request(
        `/support/disputes/${jobId}/${detail.chain.index}/decision`,
        token,
        post(body),
      ));
    } catch (failure) {
      if (failure.status !== 409) throw failure;
      setDecisionError(failure.message === "Request failed (409)"
        ? "The decision cannot be recorded yet. Refresh the dispute and check the evidence window or review status."
        : failure.message);
      return;
    }
    form.reset();
    setMessage("Human decision recorded. No funds have moved.");
  }
  async function submitDecision() {
    setSettlement(
      await request(
        `/support/disputes/${jobId}/${detail.chain.index}/rule`,
        token,
        post({ decisionId: decision.id }),
      ),
    );
    setMessage("Settlement submitted for confirmation.");
  }
  async function identityProfile(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    await request("/identity/me/profile", token, {
      method: "PUT",
      body: JSON.stringify({
        fullName: data.get("name"),
        dateOfBirth: data.get("birth"),
      }),
    });
    form.reset();
    setMessage("Identity profile saved.");
  }
  async function identityDocument(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const result = await request("/identity/me/documents", token, {
      method: "POST",
      body: data,
    });
    setIdentityCase(result.caseId);
    form.reset();
    setMessage("Document submitted for local comparison.");
  }
  async function loadIdentityReview(id) {
    setIdentityDetail(await request(`/identity/reviews/${id}`, token));
  }
  async function decideIdentity(event) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const code = String(data.get("code"));
    await request(
      `/identity/reviews/${identityDetail.id}/decision`,
      token,
      post({ approve: ["MATCHED", "MISMATCH_OVERRIDE"].includes(code), code }),
    );
    setIdentityDetail(null);
    setReviews(await request("/identity/reviews", token));
    setMessage("Identity review recorded.");
  }

  const activeToken = APPROVED_TOKENS.find((item) => item.address === selectedToken);
  const jobToken = job && APPROVED_TOKENS.find((item) => item.address === job.token && item.network === 'testnet');
  let draftTotal = null;
  if (activeToken && milestoneInput.trim()) {
    try {
      const lines = milestoneInput.split('\n').map((line) => line.trim()).filter(Boolean);
      draftTotal = formatTokenAmount(sumTokenAmounts(lines.map((line) => parseTokenAmount(line.split('|')[0].trim(), activeToken.decimals))), activeToken.decimals);
    } catch { /* Incomplete draft; validation occurs on submission. */ }
  }

  return (
    <div className="shell">
      <a className="skip-link" href="#main-content">Skip to content</a>
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark">R</span>
          <div>
            <strong>rung</strong>
            <small>WORK WITH CONFIDENCE</small>
          </div>
        </div>
        {wallet && <div className="workspace-label">WORKSPACE</div>}
        {wallet && <nav aria-label="Main navigation">
          {[
            ["jobs", "Overview"],
            ["create", "Create a job"],
            ...(canReview || canAdmin ? [["support", "Dispute review"]] : []),
            ...(process.env.NEXT_PUBLIC_SYNTHETIC_ONLY === "true" ? [] : [["identity", "Identity"]]),
          ].map(([key, label]) => (
            <button
              key={key}
              className={screen === key ? "nav-item active" : "nav-item"}
              aria-current={screen === key ? "page" : undefined}
              onClick={() => setScreen(key)}
            >
              {label}
            </button>
          ))}
        </nav>}
        <div className="sidebar-note">
          <span className="status-dot" /> Stellar testnet{" "}
          <p>Test funds only. Contract state is the source of truth.</p>
        </div>
      </aside>
      <main className="main" id="main-content">
        <header className="topbar">
          <div>
            <span className="eyebrow">MILESTONE ESCROW</span>
            <h1>
              {screen === "jobs"
                ? "Your workspace"
                : screen === "create"
                  ? "Create a job"
                  : screen === "support"
                    ? "Dispute review"
                    : "Identity review"}
            </h1>
          </div>
          <div className="wallet">
            {wallet ? (
              <>
                <span>{short(wallet)}</span>
                <button className="secondary small" onClick={disconnect}>
                  Disconnect
                </button>
              </>
            ) : (
              <button disabled={busy} onClick={() => run(connect)}>
                Connect Freighter
              </button>
            )}
          </div>
        </header>
        <div className="content">
          {process.env.NEXT_PUBLIC_SYNTHETIC_ONLY === "true" && (
            <div className="notice" role="note">
              Public testnet demo: use test wallets and synthetic evidence only. Do not upload real personal or business documents.
            </div>
          )}
          {error && (
            <div role="alert" className="notice error">
              {error}
            </div>
          )}
          {message && (
            <div role="status" className="notice">
              {message}
            </div>
          )}
          {!wallet && <PublicIntro busy={busy} onConnect={() => run(connect)} />}
          {wallet && screen === "jobs" && (
            <>
              <div className="section-head">
                <div>
                  <span className="eyebrow">CONTRACT STATE</span>
                  <h2>Find a job</h2>
                  <p>
                    Enter an on-chain job ID to view its current milestones.
                  </p>
                </div>
                <button
                  className="secondary"
                  onClick={() => setScreen("create")}
                >
                  + New job
                </button>
              </div>
              <div className="actions profile-actions">
                <button
                  className="secondary"
                  disabled={busy}
                  onClick={() =>
                    run(async () => {
                      setProfile(
                        await request("/freelancers/me", token, post({})),
                      );
                      setMessage("Freelancer profile ready.");
                    })
                  }
                >
                  Create my freelancer profile
                </button>
                <button
                  className="secondary"
                  disabled={busy}
                  onClick={() =>
                    run(async () =>
                      setReputation(
                        await request(`/reputation/${wallet}`, token),
                      ),
                    )
                  }
                >
                  Check earned reputation
                </button>
                {profile && (
                  <span className="muted">
                    Profile tier: {profile.tier}
                    {profile.verified ? " · manual verification" : ""}
                  </span>
                )}
                {reputation && (
                  <span className="muted">
                    {reputation.canPromote
                      ? `${reputation.tier} · ${reputation.eligibleJobs} qualifying jobs`
                      : reputation.reason}
                  </span>
                )}
              </div>
              <section className="card">
                <div className="section-head">
                  <div>
                    <h3>Your indexed jobs</h3>
                    <p>
                      Find jobs for your connected wallet, or open a job by ID.
                    </p>
                  </div>
                  <button
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                      run(async () => setMyJobs(await request("/jobs", token)))
                    }
                  >
                    Load my jobs
                  </button>
                </div>
                {myJobs && (
                  <>
                    <p className={myJobs.indexState === "CURRENT" ? "muted" : "discovery-status"} role="status">
                      {discoveryStatus(myJobs.indexState)}
                    </p>
                    {myJobs.items.length ? (
                      myJobs.items.map((item) => (
                        <button
                          className="queue-row"
                          key={item.jobId}
                          onClick={() => run(() => loadJob(item.jobId))}
                        >
                          <span>#{item.jobId}</span>
                          <strong>
                            {item.title || "Metadata unavailable"}
                          </strong>
                          <span>{contractStatusLabel(item.status)}</span>
                        </button>
                      ))
                    ) : (
                      <p>{myJobs.indexState === "CURRENT"
                        ? "No jobs found on this page."
                        : "No jobs are listed on this page yet."}</p>
                    )}
                    {myJobs.nextJobId !== null && (
                      <button
                        className="secondary"
                        disabled={busy}
                        onClick={() =>
                          run(async () =>
                            setMyJobs(
                              await request(
                                `/jobs?afterJobId=${myJobs.nextJobId}`,
                                token,
                              ),
                            ),
                          )
                        }
                      >
                        Next page
                      </button>
                    )}
                  </>
                )}
              </section>
              <form
                className="search card"
                onSubmit={(e) => {
                  e.preventDefault();
                  run(() => loadJob());
                }}
              >
                <label htmlFor="job-id">Job ID</label>
                <div className="inline">
                  <input
                    id="job-id"
                    value={jobId}
                    onChange={(e) => setJobId(e.target.value)}
                    inputMode="numeric"
                    placeholder="e.g. 1"
                    required
                  />
                  <button disabled={busy}>Open job</button>
                </div>
              </form>
              {job && (
                <>
                  <div className="job-heading">
                    <div>
                      <span className="eyebrow">JOB #{job.id}</span>
                      <h2>{metadata?.title || "On-chain job"}</h2>
                      <p>
                        {metadata?.description ||
                          "Off-chain metadata is unavailable. Contract state is shown below."}
                      </p>
                    </div>
                    <span className="pill">{contractStatusLabel(job.status)}</span>
                  </div>
                  {!metadata && wallet === job.client && (
                    <section className="card">
                      <h3>Restore job metadata</h3>
                      <p>
                        Enter the original terms for this funded job; this does
                        not create another on-chain job.
                      </p>
                      <form onSubmit={(e) => { e.preventDefault(); run(() => recoverMetadata(e)); }}>
                        <label>
                          Job title
                          <input name="title" required maxLength={200} />
                        </label>
                        <label>
                          Description
                          <textarea
                            name="description"
                            required
                            maxLength={10000}
                          />
                        </label>
                        <label>
                          Milestones, one per line: title | acceptance criteria
                          <textarea name="milestones" required />
                        </label>
                        <button disabled={busy}>Save metadata</button>
                      </form>
                    </section>
                  )}
                  <div className="stats">
                    <div>
                      <small>JOB TOTAL</small>
                      <strong>{jobToken ? `${formatTokenAmount(job.total, jobToken.decimals)} ${jobToken.symbol}` : job.total}</strong>
                      <span>{jobToken ? 'initial funding' : 'initial funding · token base units'}</span>
                    </div>
                    <div>
                      <small>CLIENT</small>
                      <strong>{short(job.client)}</strong>
                      <span>
                        {wallet === job.client
                          ? "Your wallet"
                          : "Project owner"}
                      </span>
                    </div>
                    <div>
                      <small>FREELANCER</small>
                      <strong>{short(job.freelancer)}</strong>
                      <span>
                        {wallet === job.freelancer
                          ? "Your wallet"
                          : "Service provider"}
                      </span>
                    </div>
                  </div>
                  <p className="muted">Payment token: {jobToken ? `${jobToken.name} (${jobToken.symbol})` : 'Unknown token'} · <code>{job.token || 'address unavailable'}</code> · Arbiter: <code>{job.arbiter}</code></p>
                  <div className="section-head">
                    <div>
                      <span className="eyebrow">PROJECT PROGRESS</span>
                      <h2>Milestones</h2>
                    </div>
                  </div>
                  <WindowSummary terms={job.terms} />
                  {job.milestones.map((m, index) => (
                    <article className="card milestone" key={index}>
                      {arbiterDecisions[index] && (
                        <section className="notice">
                          <h3>Arbiter decision</h3>
                          <p>
                            <strong>Ruling:</strong> {arbiterDecisions[index].ruling}
                            {typeof arbiterDecisions[index].splitBpsToFreelancer === "number" &&
                              ` (${arbiterDecisions[index].splitBpsToFreelancer / 100}% to freelancer)`}
                          </p>
                          <p>
                            <strong>Reasoning:</strong> {arbiterDecisions[index].reason}
                          </p>
                          <small>
                            {decisionStatusLabel(arbiterDecisions[index].settlementStatus)}
                          </small>
                        </section>
                      )}
                      <div className="milestone-top">
                        <div className="number">
                          {String(index + 1).padStart(2, "0")}
                        </div>
                        <div className="milestone-title">
                          <h3>
                            {metadata?.milestones?.[index]?.title ||
                              `Milestone ${index + 1}`}
                          </h3>
                          <p>
                            {metadata?.milestones?.[index]
                              ?.acceptanceCriteria ||
                              "Acceptance criteria unavailable."}
                          </p>
                        </div>
                        <div className="amount">
                          <strong>{jobToken ? `${formatTokenAmount(m.amount, jobToken.decimals)} ${jobToken.symbol}` : `${m.amount} base units`}</strong>
                          <span className="pill">{contractStatusLabel(m.status)}</span>
                        </div>
                      </div>
                      <div className="actions">
                        {wallet === job.client &&
                          job.status === "AwaitingAcceptance" &&
                          index === 0 && (
                            <button
                              className="secondary"
                              disabled={busy}
                              onClick={() =>
                                run(() => action("cancel_before_start", null))
                              }
                            >
                              Cancel & refund
                            </button>
                          )}
                        {wallet === job.freelancer &&
                          job.status === "AwaitingAcceptance" &&
                          index === 0 && (
                            <button
                              disabled={busy}
                              onClick={() =>
                                run(() => action("accept_job", null))
                              }
                            >
                              Accept job
                            </button>
                          )}
                        {wallet === job.client &&
                          job.status === "Active" &&
                          index === 0 && (
                            <button
                              className="secondary"
                              disabled={busy}
                              onClick={() =>
                                run(() => action("reclaim_inactive", null))
                              }
                            >
                              Reclaim if inactive
                            </button>
                          )}
                        {m.status === "Submitted" && wallet === job.client && (
                          <button
                            disabled={busy}
                            onClick={() =>
                              run(() => action("approve_milestone", index))
                            }
                          >
                            Approve & release
                          </button>
                        )}
                        {m.status === "Submitted" && (
                          <button
                            className="secondary"
                            disabled={busy}
                            onClick={() =>
                              run(() => action("claim_after_window", index))
                            }
                          >
                            Claim after window
                          </button>
                        )}
                        {m.status === "Disputed" && (
                          <>
                            <button
                              className="secondary"
                              disabled={busy}
                              onClick={() =>
                                run(() => action("arbiter_timeout", index))
                              }
                            >
                              Claim arbiter timeout
                            </button>
                            {canReview && (
                              <button
                                className="secondary"
                                onClick={() =>
                                  run(() => loadDetail(jobId, index))
                                }
                              >
                                Reviewer detail
                              </button>
                            )}
                          </>
                        )}
                      </div>
                      {m.status === "Pending" &&
                        wallet === job.freelancer &&
                        job.status === "Active" &&
                        index > 0 &&
                        !TERMINAL_MILESTONE_STATUSES.has(
                          job.milestones[index - 1].status,
                        ) && (
                          <p className="muted">
                            Settle milestone {index} before submitting milestone{" "}
                            {index + 1}.
                          </p>
                        )}
                      {((m.status === "Pending" &&
                        wallet === job.freelancer &&
                        job.status === "Active" &&
                        (index === 0 ||
                          TERMINAL_MILESTONE_STATUSES.has(
                            job.milestones[index - 1].status,
                          ))) ||
                        (m.status === "Submitted" && wallet === job.client) ||
                        (m.status === "Disputed" &&
                          [job.client, job.freelancer].includes(wallet))) && (
                        <form
                          className="evidence-form"
                          onSubmit={(e) => {
                            e.preventDefault();
                            run(() =>
                              evidenceAction(
                                e,
                                index,
                                m.status === "Pending"
                                  ? "submit_milestone"
                                  : m.status === "Submitted"
                                    ? "raise_dispute"
                                    : "add_evidence",
                              ),
                            );
                          }}
                        >
                          <label>
                            Evidence file{" "}
                            <span className="muted">
                              Text or PDF, up to 1 MiB
                            </span>
                            <input
                              name="file"
                              type="file"
                              accept=".txt,.pdf,text/plain,application/pdf"
                              required
                            />
                          </label>
                          <button disabled={busy}>
                            {m.status === "Pending"
                              ? "Upload & submit"
                              : m.status === "Submitted"
                                ? "Upload & dispute"
                                : "Add evidence"}
                          </button>
                          {evidence[index] && (
                            <>
                              <small>Uploaded hash: {evidence[index]}</small>
                              <button
                                type="button"
                                className="secondary small"
                                disabled={busy}
                                onClick={() =>
                                  run(() =>
                                    action(
                                      m.status === "Pending"
                                        ? "submit_milestone"
                                        : m.status === "Submitted"
                                          ? "raise_dispute"
                                          : "add_evidence",
                                      index,
                                      m.status === "Disputed"
                                        ? [
                                            scAddress(wallet),
                                            scHash(evidence[index]),
                                          ]
                                        : [scHash(evidence[index])],
                                    ),
                                  )
                                }
                              >
                                Retry with uploaded hash
                              </button>
                            </>
                          )}
                        </form>
                      )}
                      {m.status === "Disputed" &&
                        [job.client, job.freelancer].includes(wallet) && (
                          <form
                            className="statement-form"
                            onSubmit={(e) => { e.preventDefault(); run(() => statement(e, index)); }}
                          >
                            <label>
                              Statement
                              <textarea
                                name="statement"
                                required
                                maxLength={10000}
                              />
                            </label>
                            <button className="secondary" disabled={busy}>
                              Save statement
                            </button>
                          </form>
                        )}
                    </article>
                  ))}
                </>
              )}
            </>
          )}
          {wallet && screen === "create" && (
            <section className="card form-card">
              <span className="eyebrow">STEP 01 / DEFINE THE AGREEMENT</span>
              <h2>Set the terms together.</h2>
              <p>
                The full amount is funded on-chain when you create the job.
                Enter amounts in the selected token. Choose a duration for each window.
              </p>
              <form ref={createForm} onChange={() => setJobPreview(null)} onSubmit={(e) => { e.preventDefault(); run(() => createJob(e)); }}>
                <div className="grid">
                  <label>
                    Job title
                    <input name="title" required maxLength={200} />
                  </label>
                  <label>
                    Freelancer wallet
                    <input
                      name="freelancer"
                      value={freelancerAddress}
                      onChange={(e) => setFreelancerAddress(e.target.value)}
                      required
                      placeholder="G…"
                    />
                    <button
                      type="button"
                      className="text-button"
                      onClick={() =>
                        run(async () => {
                          const result = await request(
                            `/freelancers/${freelancerAddress}`,
                            null,
                          );
                          const suggested = durationInput(result.reviewWindowSecs);
                          if (!suggested) throw new Error("A suggested review window is not available for this freelancer.");
                          setReviewWindow(suggested.value);
                          setReviewUnit(suggested.unit);
                          setTierHint(
                            `${result.tier} tier suggests ${formatDuration(result.reviewWindowSecs)}${result.verified ? " (manual verification)" : ""}.`,
                          );
                        })
                      }
                    >
                      Use suggested review window
                    </button>
                    {tierHint && <span className="muted"> {tierHint}</span>}
                  </label>
                </div>
                <div className="token-picker">
                  <label htmlFor="token-search">Search approved payment tokens</label>
                  <input id="token-search" value={tokenSearch} onChange={(e) => {
                    const query = e.target.value.toLowerCase().trim();
                    setTokenSearch(e.target.value);
                    if (!APPROVED_TOKENS.some((item) => item.address === selectedToken && `${item.name} ${item.symbol}`.toLowerCase().includes(query))) setSelectedToken('');
                  }} placeholder="Search by name or symbol" />
                  <label htmlFor="payment-token">Payment token</label>
                  <select id="payment-token" value={APPROVED_TOKENS.some((item) => item.address === selectedToken && `${item.name} ${item.symbol}`.toLowerCase().includes(tokenSearch.toLowerCase().trim())) ? selectedToken : ''} onChange={(e) => setSelectedToken(e.target.value)}>
                    <option value="" disabled>Select an approved token</option>
                    {APPROVED_TOKENS.filter((item) => `${item.name} ${item.symbol}`.toLowerCase().includes(tokenSearch.toLowerCase().trim())).map((item) => (
                      <option key={item.address} value={item.address}>{item.name} ({item.symbol}) · Stellar testnet · {short(item.address)}</option>
                    ))}
                  </select>
                  {!APPROVED_TOKENS.some((item) => `${item.name} ${item.symbol}`.toLowerCase().includes(tokenSearch.toLowerCase().trim())) && <p>No approved tokens match your search.</p>}
                  <p className="muted">Dispute review: Rung’s designated arbiter.</p>
                  <details><summary>View agreement addresses</summary><p>Arbiter: <code>{ARBITER || 'Not configured'}</code><br />Token: <code>{activeToken?.address || 'Not configured'}</code></p></details>
                </div>
                <label>
                  Description
                  <textarea name="description" required maxLength={10000} />
                </label>
                <label>
                  Milestones{" "}
                  <span className="muted">
                    One per line: amount | title | acceptance criteria
                  </span>
                  <textarea
                    name="milestones"
                    required
                    value={milestoneInput}
                    onChange={(e) => setMilestoneInput(e.target.value)}
                    placeholder="1.5 | First draft | Deliver the agreed draft"
                  />
                </label>
                {draftTotal !== null && <p>Milestone total: <strong>{draftTotal} {activeToken.symbol}</strong></p>}
                <div className="grid four">
                  <DurationField name="review" label="Review window" description="Time to review a submission." value={reviewWindow} onChange={(e) => setReviewWindow(e.target.value)} unit={reviewUnit} onUnitChange={(e) => setReviewUnit(e.target.value)} />
                  <DurationField name="dispute" label="Evidence window" description="Time to add dispute evidence." defaultValue="1" />
                  <DurationField name="arbiterWindow" label="Arbiter window" description="Time for the arbiter to resolve a dispute." defaultValue="1" />
                  <DurationField name="inactivity" label="Inactivity window" description="Time before inactive funds can be reclaimed." defaultValue="7" />
                </div>
                <label>
                  Arbiter fee ({activeToken?.symbol || 'selected token'})
                  <input
                    name="fee"
                    type="text"
                    inputMode="decimal"
                    defaultValue="0"
                    required
                  />
                </label>
                <button disabled={busy}>Review job</button>
                {jobPreview && (
                  <section className="review-panel" aria-labelledby="job-review-title">
                    <h3 id="job-review-title">Review before signing</h3>
                    <p>Creating this job asks your wallet to lock the full amount on Stellar testnet.</p>
                    <dl>
                      <div><dt>Job</dt><dd>{jobPreview.draft.title}</dd></div>
                      <div><dt>Freelancer</dt><dd><code>{jobPreview.freelancer}</code></dd></div>
                      <div><dt>Amount to fund</dt><dd>{formatTokenAmount(jobPreview.total, jobPreview.paymentToken.decimals)} {jobPreview.paymentToken.symbol}</dd></div>
                      <div><dt>Payment token</dt><dd>{jobPreview.paymentToken.name} ({jobPreview.paymentToken.symbol}) · Stellar testnet<br /><code>{jobPreview.paymentToken.address}</code></dd></div>
                      <div><dt>Dispute reviewer</dt><dd>Rung’s designated arbiter<br /><code>{ARBITER}</code></dd></div>
                      <div><dt>Arbiter fee per disputed milestone</dt><dd>{formatTokenAmount(jobPreview.contractTerms.arbiter_fee, jobPreview.paymentToken.decimals)} {jobPreview.paymentToken.symbol}</dd></div>
                      <div><dt>Review window</dt><dd>{formatDuration(jobPreview.contractTerms.review_window)}</dd></div>
                      <div><dt>Evidence window</dt><dd>{formatDuration(jobPreview.contractTerms.dispute_window)}</dd></div>
                      <div><dt>Arbiter window</dt><dd>{formatDuration(jobPreview.contractTerms.arbiter_window)}</dd></div>
                      <div><dt>Inactivity window</dt><dd>{formatDuration(jobPreview.contractTerms.inactivity_window)}</dd></div>
                    </dl>
                    <h4>Milestones</h4>
                    <ol>{jobPreview.rows.map((row, index) => <li key={index}><strong>{row.title}</strong> · {formatTokenAmount(row.amount, jobPreview.paymentToken.decimals)} {jobPreview.paymentToken.symbol}<br />{row.acceptanceCriteria}</li>)}</ol>
                    <p>Platform fees and network fees may apply. Check the wallet transaction before signing.</p>
                    <button type="button" disabled={busy} onClick={() => run(confirmCreateJob)}>Continue to wallet</button>
                  </section>
                )}
              </form>
              {pendingMetadata && (
                <div className="notice error">
                  Job #{pendingMetadata.onChainJobId} was created, but metadata
                  was not saved.{" "}
                  <button
                    className="secondary small"
                    disabled={busy}
                    onClick={() => run(saveMetadata)}
                  >
                    Retry metadata
                  </button>
                </div>
              )}
            </section>
          )}
          {wallet && screen === "support" && (
            <>
              <div className="section-head">
                <div>
                  <span className="eyebrow">HUMAN-LED DECISIONS</span>
                  <h2>Open disputes</h2>
                  <p>
                    The agent advises. An authorized human reviewer decides.
                  </p>
                </div>
                <div className="actions">
                  {canReview && (
                    <button disabled={busy} onClick={() => run(loadQueue)}>
                      Load queue
                    </button>
                  )}
                  {canAdmin && (
                    <>
                      <button
                        className="secondary"
                        disabled={busy}
                        onClick={() =>
                          run(async () => {
                            await request("/admin/agent/stop", token, post({}));
                            setMessage(
                              "Agent stopped. Active late results will be discarded.",
                            );
                          })
                        }
                      >
                        Stop agent
                      </button>
                      <button
                        className="secondary"
                        disabled={busy}
                        onClick={() =>
                          run(async () => {
                            await request(
                              "/admin/agent/resume",
                              token,
                              post({}),
                            );
                            setMessage("Agent resumed.");
                          })
                        }
                      >
                        Resume agent
                      </button>
                    </>
                  )}
                </div>
              </div>
              {queue && (
                <div className="card">
                  {queue.items.length ? (
                    queue.items.map((item) => (
                      <button
                        key={`${item.jobId}-${item.index}`}
                        className="queue-row"
                        onClick={() =>
                          run(() => loadDetail(item.jobId, item.index))
                        }
                      >
                        <span>
                          #{item.jobId} · milestone {item.index + 1}
                        </span>
                        <strong>{item.title}</strong>
                        <span>
                          {item.recommendationStale
                            ? "Recommendation stale"
                            : "Open"}{" "}
                          →
                        </span>
                      </button>
                    ))
                  ) : (
                    <p>No disputes on this page.</p>
                  )}
                  {queue.nextJobId !== null && (
                    <button
                      className="secondary"
                      onClick={() =>
                        run(async () =>
                          setQueue(
                            await request(
                              `/support/disputes?afterJobId=${queue.nextJobId}&afterIndex=${queue.nextIndex}`,
                              token,
                            ),
                          ),
                        )
                      }
                    >
                      Next page
                    </button>
                  )}
                </div>
              )}
              {canReview && (
                <form
                  className="card search"
                  onSubmit={(e) => {
                    e.preventDefault();
                    const data = new FormData(e.currentTarget);
                    run(() =>
                      loadDetail(data.get("job"), Number(data.get("index"))),
                    );
                  }}
                >
                  <div className="inline">
                    <label>
                      Job ID
                      <input name="job" defaultValue={jobId} required />
                    </label>
                    <label>
                      Milestone index
                      <input
                        name="index"
                        type="number"
                        min="0"
                        defaultValue="0"
                        required
                      />
                    </label>
                    <button disabled={busy}>Open dispute</button>
                  </div>
                </form>
              )}
              {detail && (
                <section className="card">
                  <span className="eyebrow">
                    JOB #{jobId} / MILESTONE {detail.chain.index + 1}
                  </span>
                  <h2>{detail.metadata.milestoneTitle}</h2>
                  <p>{detail.metadata.acceptanceCriteria}</p>
                  <WindowSummary terms={detail.chain.terms} />
                  <div className="grid">
                    <div>
                      <h3>Statements</h3>
                      {detail.statements.map((s) => (
                        <p key={s.author}>
                          <b>{short(s.author)}:</b> {s.text}
                        </p>
                      ))}
                    </div>
                    <div>
                      <h3>Evidence</h3>
                      {detail.evidence.map((item) => (
                        <p key={item.id}>
                          <code>{short(item.hash)}</code> ·{" "}
                          {item.onChain ? "On chain" : "Not anchored"}{" "}
                          <button
                            className="text-button"
                            onClick={() =>
                              run(async () => {
                                const response = await fetch(
                                  apiUrl(item.downloadPath),
                                  {
                                    headers: {
                                      Authorization: `Bearer ${token}`,
                                    },
                                  },
                                );
                                if (!response.ok)
                                  throw new Error("Download unavailable.");
                                const blob = await response.blob();
                                const url = URL.createObjectURL(blob);
                                const a = document.createElement("a");
                                a.href = url;
                                a.download = "evidence";
                                a.click();
                                URL.revokeObjectURL(url);
                              })
                            }
                          >
                            Download
                          </button>
                        </p>
                      ))}
                    </div>
                  </div>
                  <div className="actions">
                    <button
                      disabled={busy}
                      onClick={() =>
                        run(async () => {
                          const recommendation = await request(
                            `/disputes/${jobId}/${detail.chain.index}/analyze`,
                            token,
                            post({}),
                          );
                          setDetail({
                            ...detail,
                            recommendation,
                            recommendationStatus: "CURRENT",
                          });
                          setMessage("Advisory recommendation ready.");
                        })
                      }
                    >
                      Run agent
                    </button>
                    <button
                      className="secondary"
                      disabled={busy}
                      onClick={() =>
                        run(async () =>
                          setSettlement(
                            await request(
                              `/support/disputes/${jobId}/${detail.chain.index}/settlement`,
                              token,
                            ),
                          ),
                        )
                      }
                    >
                      Check settlement
                    </button>
                    <button
                      className="secondary"
                      disabled={busy}
                      onClick={() =>
                        run(async () => {
                          await request(
                            `/support/disputes/${jobId}/${detail.chain.index}/unseal`,
                            token,
                            post({}),
                          );
                          setDecision(null);
                          setDecisionError("");
                          setMessage("Review unsealed.");
                        })
                      }
                    >
                      Unseal review
                    </button>
                    <span className="muted">{detail.recommendationStatus}</span>
                  </div>
                  {detail.recommendation && (
                    <RecommendationCard recommendation={detail.recommendation} evidence={detail.evidence} />
                  )}
                  <form onSubmit={(e) => { e.preventDefault(); run(() => decide(e)); }}>
                    <h3>Record a human decision</h3>
                    <p>
                      Decisions can be recorded after the evidence window
                      closes.
                    </p>
                    <div className="grid">
                      <label>
                        Ruling
                        <select name="ruling" defaultValue="ToFreelancer">
                          <option>ToFreelancer</option>
                          <option>ToClient</option>
                          <option>Split</option>
                        </select>
                      </label>
                      <label>
                        Freelancer share in basis points (split only)
                        <input name="split" type="number" min="1" max="9999" />
                      </label>
                    </div>
                    <label>
                      Reason
                      <textarea name="reason" required maxLength={4000} />
                    </label>
                    {decisionError && <div className="notice error" role="alert">{decisionError}</div>}
                    <button disabled={busy}>Record decision</button>
                  </form>
                  {decision && (
                    <div className="notice">
                      Decision {decision.id} recorded.{" "}
                      <button
                        disabled={busy}
                        onClick={() => run(submitDecision)}
                      >
                        Submit settlement
                      </button>
                    </div>
                  )}
                  {settlement && (
                    <div className="notice">
                      Settlement: {decisionStatusLabel(settlement.state)}{" "}
                      {settlement.transactionHash && (
                        <code>{settlement.transactionHash}</code>
                      )}{" "}
                      <button
                        className="secondary small"
                        onClick={() =>
                          run(async () =>
                            setSettlement(
                              await request(
                                `/support/disputes/${jobId}/${detail.chain.index}/settlement`,
                                token,
                              ),
                            ),
                          )
                        }
                      >
                        Refresh status
                      </button>{" "}
                      <button
                        className="secondary small"
                        onClick={() =>
                          run(async () =>
                            setSettlement(
                              await request(
                                `/support/disputes/${jobId}/${detail.chain.index}/settlement/recover`,
                                token,
                                post({}),
                              ),
                            ),
                          )
                        }
                      >
                        Recover expired attempt
                      </button>
                    </div>
                  )}
                </section>
              )}
            </>
          )}
          {wallet && screen === "identity" && (
            <>
              <div className="section-head">
                <div>
                  <span className="eyebrow">DOCUMENT MATCH ONLY</span>
                  <h2>Identity review</h2>
                  <p>
                    This workflow does not verify an issuer or establish
                    liveness. Real-document intake is disabled until privacy and
                    sandbox controls are approved.
                  </p>
                </div>
                <button
                  className="secondary"
                  disabled={busy}
                  onClick={() =>
                    run(async () => {
                      const status = await request(
                        "/identity/me/status",
                        token,
                      );
                      setIdentity(status);
                      setIdentityCase(status.id);
                    })
                  }
                >
                  Check status
                </button>
              </div>
              {identity && (
                <div className="notice">
                  Status: {identity.status} · assurance: {identity.assurance}
                </div>
              )}
              <div className="actions">
                <button
                  className="secondary small"
                  disabled={busy}
                  onClick={() => {
                    if (
                      window.confirm(
                        "Request deletion of your profile and document data? Wallet-linked audit records remain, and data under legal hold cannot be deleted.",
                      )
                    )
                      run(async () => {
                        await request("/identity/me", token, {
                          method: "DELETE",
                        });
                        setIdentity(null);
                        setIdentityCase("");
                        setMessage(
                          "Profile and document data removed from the primary store. Wallet-linked audit records and backup requests remain.",
                        );
                      });
                  }}
                >
                  Request identity erasure
                </button>
              </div>
              <div className="grid">
                <section className="card">
                  <h3>Your profile</h3>
                  <form onSubmit={(e) => { e.preventDefault(); run(() => identityProfile(e)); }}>
                    <label>
                      Full name
                      <input name="name" required maxLength={200} />
                    </label>
                    <label>
                      Date of birth
                      <input name="birth" type="date" required />
                    </label>
                    <button disabled={busy}>Save profile</button>
                  </form>
                </section>
                <section className="card">
                  <h3>Submit document</h3>
                  <form onSubmit={(e) => { e.preventDefault(); run(() => identityDocument(e)); }}>
                    <label>
                      Issuing country code
                      <input
                        name="country"
                        pattern="[A-Za-z]{2}"
                        maxLength={2}
                        required
                        placeholder="NG"
                      />
                    </label>
                    <label>
                      Document type
                      <select name="type">
                        <option value="passport">Passport</option>
                        <option value="national_id">National ID</option>
                      </select>
                    </label>
                    <label>
                      Document number
                      <input name="number" required />
                    </label>
                    <label>
                      Document
                      <input
                        name="document"
                        type="file"
                        accept=".pdf,.png,.jpg,.jpeg"
                        required
                      />
                    </label>
                    <button disabled={busy}>Submit securely</button>
                  </form>
                  {identityCase && (
                    <button
                      className="secondary"
                      disabled={busy}
                      onClick={() =>
                        run(async () => {
                          await request(
                            `/identity/me/cases/${identityCase}/compare`,
                            token,
                            post({}),
                          );
                          setMessage(
                            "Local comparison complete; awaiting human review.",
                          );
                        })
                      }
                    >
                      Run local comparison
                    </button>
                  )}
                </section>
              </div>
              {canReviewIdentity && (
                <section className="card">
                  <h3>Reviewer queue</h3>
                  <p>
                    Available only to wallets with identity-review permission.
                  </p>
                  <button
                    className="secondary"
                    onClick={() =>
                      run(async () =>
                        setReviews(await request("/identity/reviews", token)),
                      )
                    }
                  >
                    Load review queue
                  </button>
                  {reviews?.map((item) => (
                    <button
                      className="queue-row"
                      key={item.id}
                      onClick={() => run(() => loadIdentityReview(item.id))}
                    >
                      {short(item.wallet)} · {item.status} →
                    </button>
                  ))}
                  {identityDetail && (
                    <>
                      <pre>{JSON.stringify(identityDetail, null, 2)}</pre>
                      <p>
                        Compare the source document before making a decision.
                      </p>
                      <button
                        className="secondary"
                        onClick={() =>
                          run(async () => {
                            const response = await fetch(
                              apiUrl(
                                `/identity/reviews/${identityDetail.id}/document`,
                              ),
                              { headers: { Authorization: `Bearer ${token}` } },
                            );
                            if (!response.ok)
                              throw new Error("Document unavailable.");
                            const url = URL.createObjectURL(
                              await response.blob(),
                            );
                            const a = document.createElement("a");
                            a.href = url;
                            a.download = "identity-document";
                            a.click();
                            URL.revokeObjectURL(url);
                          })
                        }
                      >
                        Download document
                      </button>
                      <form onSubmit={(e) => { e.preventDefault(); run(() => decideIdentity(e)); }}>
                        <label>
                          Decision
                          <select name="code">
                            <option value="MATCHED">Approve: matched</option>
                            <option value="MISMATCH_OVERRIDE">
                              Approve: mismatch override
                            </option>
                            <option value="MISMATCH">Reject: mismatch</option>
                            <option value="UNREADABLE">
                              Reject: unreadable
                            </option>
                            <option value="FRAUD_SUSPECTED">
                              Reject: suspected fraud
                            </option>
                          </select>
                        </label>
                        <button disabled={busy}>Record review</button>
                      </form>
                    </>
                  )}
                </section>
              )}
            </>
          )}
        </div>
        <footer>
          Rung · Stellar testnet <span>Built for fairer work.</span>
        </footer>
      </main>
    </div>
  );
}
