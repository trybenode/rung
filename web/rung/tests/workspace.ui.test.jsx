import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';

const stellar = vi.hoisted(() => ({
  connectWallet: vi.fn(), signChallenge: vi.fn(), invoke: vi.fn(),
  address: vi.fn((v) => v), amounts: vi.fn((v) => v),
  hash: vi.fn((v) => v), id: vi.fn((v) => v), terms: vi.fn((v) => v),
}));
vi.mock('../src/lib/stellar', () => stellar);
import Home from '../src/app/page.jsx';

const wallet = 'G' + 'A'.repeat(55);
const freelancer = 'G' + 'B'.repeat(55);
const arbiter = 'G' + 'C'.repeat(55);
const tokenContract = 'C' + 'D'.repeat(55);
const accessToken = `header.${btoa(JSON.stringify({ scope: 'rung.user' }))}.signature`;
const json = (value, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } });
let requests;
let loginToken;

beforeEach(() => {
  requests = [];
  loginToken = accessToken;
  stellar.connectWallet.mockResolvedValue(wallet);
  stellar.signChallenge.mockResolvedValue('synthetic-signature');
  stellar.invoke.mockResolvedValue({ hash: 'a'.repeat(64), value: 3 });
  globalThis.fetch = vi.fn(async (url, options = {}) => {
    const path = new URL(url).pathname;
    requests.push({ path, ...options });
    if (path === '/auth/challenge') return json({ challengeId: 'synthetic', message: 'challenge' });
    if (path === '/auth/verify') return json({ accessToken: loginToken, tokenType: 'Bearer' });
    if (path === '/identity/me/profile') return new Response(null, { status: 204 });
    if (path === '/jobs' && options.method === 'POST') return json({ onChainJobId: 3 });
    if (path === '/jobs/3/chain') return json({ id: 3, client: wallet, freelancer, arbiter, total: '100', status: 'AwaitingAcceptance', terms: { reviewWindow: '100' }, milestones: [{ amount: '100', status: 'Pending' }] });
    if (path === '/jobs/3/decisions') return json([]);
    if (path === '/jobs/3') return json({ title: 'Synthetic job', description: 'Test project', milestones: [{ title: 'Draft', acceptanceCriteria: 'Deliver draft' }] });
    return json({ message: 'Not found' }, 404);
  });
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals(); vi.unstubAllEnvs(); });

async function connect() {
  render(<Home />);
  fireEvent.click(screen.getByRole('button', { name: /Connect Freighter/i }));
  await screen.findByText('Wallet connected to testnet.');
}

describe('workspace interactions', () => {
  it('shows a wallet error and re-enables connection', async () => {
    stellar.connectWallet.mockRejectedValueOnce(new Error('Freighter was not detected.'));
    render(<Home />);
    fireEvent.click(screen.getByRole('button', { name: /Connect Freighter/i }));
    expect((await screen.findByRole('alert')).textContent).toContain('Freighter was not detected.');
    expect(screen.getByRole('button', { name: /Connect Freighter/i }).disabled).toBe(false);
    expect(screen.queryByText(/Opening Freighter/)).toBeNull();
  });

  it('shows an unreachable backend and re-enables connection', async () => {
    globalThis.fetch = vi.fn(async () => { throw new TypeError('Failed to fetch'); });
    render(<Home />);
    fireEvent.click(screen.getByRole('button', { name: /Connect Freighter/i }));
    expect((await screen.findByRole('alert')).textContent).toMatch(/cannot reach the backend/i);
    expect(screen.getByRole('button', { name: /Connect Freighter/i }).disabled).toBe(false);
  });

  it('connects a user, hides reviewer controls, and submits an identity profile', async () => {
    await connect();
    expect(screen.queryByRole('button', { name: 'Dispute review' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Identity' }));
    fireEvent.change(screen.getByLabelText('Full name'), { target: { value: 'Synthetic Example' } });
    fireEvent.change(screen.getByLabelText('Date of birth'), { target: { value: '1990-01-01' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save profile' }));
    await screen.findByText('Identity profile saved.');
    expect(screen.getByLabelText('Full name').value).toBe('');
    expect(screen.getByLabelText('Date of birth').value).toBe('');
    const call = requests.find((item) => item.path === '/identity/me/profile');
    expect(call.method).toBe('PUT');
    expect(call.headers.Authorization).toBe(`Bearer ${accessToken}`);
    expect(JSON.parse(call.body)).toEqual({ fullName: 'Synthetic Example', dateOfBirth: '1990-01-01' });
  });

  it('labels the hosted demo and hides disabled identity intake', async () => {
    vi.stubEnv('NEXT_PUBLIC_SYNTHETIC_ONLY', 'true');
    await connect();
    expect(screen.getByText(/use test wallets and synthetic evidence only/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Identity' })).toBeNull();
    vi.unstubAllEnvs();
  });

  it('saves metadata only after a confirmed contract creation', async () => {
    await connect();
    fireEvent.click(screen.getByRole('button', { name: 'Create a job' }));
    fireEvent.change(screen.getByLabelText('Job title'), { target: { value: 'Synthetic job' } });
    fireEvent.change(screen.getByLabelText(/Freelancer wallet/), { target: { value: freelancer } });
    fireEvent.change(screen.getByLabelText('Arbiter wallet'), { target: { value: arbiter } });
    fireEvent.change(screen.getByLabelText('Token contract'), { target: { value: tokenContract } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Test project' } });
    fireEvent.change(screen.getByLabelText(/Milestones/), { target: { value: '100 | Draft | Deliver draft' } });
    fireEvent.change(screen.getByLabelText('Review window'), { target: { value: '2' } });
    fireEvent.change(screen.getByLabelText('Review window unit'), { target: { value: 'hours' } });
    fireEvent.change(screen.getByLabelText('Evidence window'), { target: { value: '30' } });
    fireEvent.change(screen.getByLabelText('Evidence window unit'), { target: { value: 'minutes' } });
    fireEvent.click(screen.getByRole('button', { name: /Create & fund job/i }));
    await waitFor(() => expect(stellar.invoke).toHaveBeenCalledOnce());
    await screen.findByText('Job 3 funded and metadata saved.');
    const saved = requests.find((item) => item.path === '/jobs' && item.method === 'POST');
    expect(JSON.parse(saved.body)).toMatchObject({ onChainJobId: 3, title: 'Synthetic job', milestones: [{ title: 'Draft', acceptanceCriteria: 'Deliver draft' }] });
    expect(stellar.invoke.mock.calls[0][1]).toBe('create_job');
    expect(stellar.terms).toHaveBeenCalledWith({ review_window: '7200', dispute_window: '1800', arbiter_window: '86400', inactivity_window: '604800', arbiter_fee: '0' });
    expect(screen.getByLabelText('Job title').value).toBe('');
    expect(screen.getByLabelText(/Freelancer wallet/).value).toBe('');
    expect(screen.getByLabelText('Review window').value).toBe('7');
    expect(screen.getByLabelText('Review window unit').value).toBe('days');
  });

  it('retries failed metadata without creating a second contract transaction', async () => {
    await connect();
    const originalFetch = globalThis.fetch;
    let failedOnce = false;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      if (new URL(url).pathname === '/jobs' && options.method === 'POST' && !failedOnce) {
        failedOnce = true;
        return json({ message: 'Metadata unavailable' }, 503);
      }
      return originalFetch(url, options);
    });
    fireEvent.click(screen.getByRole('button', { name: 'Create a job' }));
    for (const [label, value] of [['Job title', 'Synthetic job'], ['Freelancer wallet', freelancer], ['Arbiter wallet', arbiter], ['Token contract', tokenContract], ['Description', 'Test project'], ['Milestones', '100 | Draft | Deliver draft']]) {
      fireEvent.change(screen.getByLabelText(new RegExp(label)), { target: { value } });
    }
    fireEvent.click(screen.getByRole('button', { name: /Create & fund job/i }));
    await screen.findByRole('alert');
    expect(screen.getByLabelText('Job title').value).toBe('Synthetic job');
    fireEvent.click(screen.getByRole('button', { name: 'Retry metadata' }));
    await screen.findByText('Job metadata saved.');
    expect(stellar.invoke).toHaveBeenCalledOnce();
    expect(requests.filter((item) => item.path === '/jobs' && item.method === 'POST')).toHaveLength(1);
  });

  it('shows dispute and identity review tools only to configured reviewer roles', async () => {
    loginToken = `header.${btoa(JSON.stringify({ scope: 'rung.user rung.arbiter rung.identity_review' }))}.signature`;
    await connect();
    expect(screen.getByRole('button', { name: 'Dispute review' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Identity' }));
    expect(screen.getByRole('button', { name: 'Load review queue' })).toBeTruthy();
  });

  it('never saves job metadata when the wallet transaction fails', async () => {
    stellar.invoke.mockRejectedValueOnce(new Error('Wallet request rejected'));
    await connect();
    fireEvent.click(screen.getByRole('button', { name: 'Create a job' }));
    for (const [label, value] of [['Job title', 'Synthetic job'], ['Freelancer wallet', freelancer], ['Arbiter wallet', arbiter], ['Token contract', tokenContract], ['Description', 'Test project'], ['Milestones', '100 | Draft | Deliver draft']]) {
      fireEvent.change(screen.getByLabelText(new RegExp(label)), { target: { value } });
    }
    fireEvent.click(screen.getByRole('button', { name: /Create & fund job/i }));
    await screen.findByRole('alert');
    expect(requests.some((item) => item.path === '/jobs' && item.method === 'POST')).toBe(false);
  });

  it('blocks an early auto-release before asking the wallet to sign', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      const path = new URL(url).pathname;
      if (path === '/jobs/3/chain') {
        return json({
          id: 3, client: wallet, freelancer, arbiter, total: '100', status: 'Active',
          terms: { reviewWindow: '100' },
          milestones: [{ amount: '100', status: 'Submitted', submittedAt: 1000 }],
        });
      }
      if (path === '/jobs/3/action-check') {
        requests.push({ path, ...options });
        return json({ detail: 'The review period is still open. Auto-release becomes available in about 1 minute.' }, 409);
      }
      return originalFetch(url, options);
    });

    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));
    await screen.findByText('Synthetic job');
    fireEvent.click(screen.getByRole('button', { name: 'Claim after window' }));

    await screen.findByText('The review period is still open. Auto-release becomes available in about 1 minute.');
    expect(stellar.invoke).not.toHaveBeenCalled();
    const check = requests.find((item) => item.path === '/jobs/3/action-check');
    expect(check.method).toBe('POST');
    expect(JSON.parse(check.body)).toEqual({ action: 'claim_after_window', index: 0 });
  });

  it('captures evidence before awaiting the action check', async () => {
    stellar.connectWallet.mockResolvedValue(freelancer);
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      const path = new URL(url).pathname;
      if (path === '/jobs/3/chain') {
        return json({
          id: 3, client: wallet, freelancer, arbiter, total: '100', status: 'Active',
          terms: { reviewWindow: '100' },
          milestones: [{ amount: '100', status: 'Pending' }],
        });
      }
      if (path === '/jobs/3/milestones/0/evidence') {
        requests.push({ path, ...options });
        return json({ sha256Hex: 'a'.repeat(64) });
      }
      return originalFetch(url, options);
    });

    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));
    await screen.findByText('Synthetic job');

    const file = new File(['evidence'], 'evidence.txt', { type: 'text/plain' });
    const NativeFormData = globalThis.FormData;
    vi.stubGlobal('FormData', class extends NativeFormData {
      constructor(form) {
        super();
        if (form instanceof HTMLFormElement) this.set('file', file);
      }
    });
    fireEvent.submit(screen.getByLabelText(/Evidence file/).closest('form'));

    await screen.findByText(/Confirmed submit_milestone/);
    const upload = requests.find((item) => item.path === '/jobs/3/milestones/0/evidence');
    expect(upload.body.get('file').name).toBe('evidence.txt');
    expect(stellar.invoke.mock.calls[0][1]).toBe('submit_milestone');
  });

  it('requires the previous milestone to be settled before submission', async () => {
    stellar.connectWallet.mockResolvedValue(freelancer);
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      if (new URL(url).pathname === '/jobs/3/chain') {
        return json({
          id: 3, client: wallet, freelancer, arbiter, total: '200', status: 'Active',
          terms: { reviewWindow: '100' },
          milestones: [
            { amount: '100', status: 'Pending' },
            { amount: '100', status: 'Pending' },
          ],
        });
      }
      return originalFetch(url, options);
    });

    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));
    await screen.findByText('Synthetic job');

    expect(screen.getAllByRole('button', { name: 'Upload & submit' })).toHaveLength(1);
    expect(
      screen.getByText('Settle milestone 1 before submitting milestone 2.'),
    ).toBeTruthy();
  });

  it('shows the human arbiter ruling and rationale to a job participant', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      if (new URL(url).pathname === '/jobs/3/decisions') {
        return json([{
          milestoneIndex: 0,
          ruling: 'ToClient',
          splitBpsToFreelancer: null,
          reason: 'The delivery did not satisfy the agreed acceptance criteria.',
          settlementStatus: 'CONFIRMED',
          decidedAt: '2026-11-30T12:00:00Z',
        }]);
      }
      return originalFetch(url, options);
    });

    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));

    expect(await screen.findByText('Arbiter decision')).toBeTruthy();
    expect(screen.getByText('The delivery did not satisfy the agreed acceptance criteria.')).toBeTruthy();
    expect(screen.getByText('Confirmed on chain')).toBeTruthy();
  });

  it('shows all agreement windows as exact readable durations', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      if (new URL(url).pathname === '/jobs/3/chain') return json({
        id: 3, client: wallet, freelancer, arbiter, total: '100', status: 'Active',
        terms: { reviewWindow: '90061', disputeWindow: '3600', arbiterWindow: '120', inactivityWindow: '604800' },
        milestones: [{ amount: '100', status: 'Pending' }],
      });
      return originalFetch(url, options);
    });
    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));
    expect(await screen.findByText('1 day 1 hour 1 minute 1 second')).toBeTruthy();
    expect(screen.getByText('1 hour')).toBeTruthy();
    expect(screen.getByText('2 minutes')).toBeTruthy();
    expect(screen.getByText('7 days')).toBeTruthy();
  });

  it('lets a reviewer open a job without requesting participant-only decisions', async () => {
    loginToken = `header.${btoa(JSON.stringify({ scope: 'rung.user rung.arbiter' }))}.signature`;
    stellar.connectWallet.mockResolvedValue(arbiter);

    await connect();
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open job' }));

    expect(await screen.findByText('Synthetic job')).toBeTruthy();
    expect(requests.some((item) => item.path === '/jobs/3/decisions')).toBe(false);
  });

  it('explains when job discovery has not been initialized', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      if (new URL(url).pathname === '/jobs' && options.method !== 'POST') {
        return json({ items: [], nextJobId: null, indexState: 'UNINITIALIZED' });
      }
      return originalFetch(url, options);
    });
    await connect();
    fireEvent.click(screen.getByRole('button', { name: 'Load my jobs' }));
    expect(await screen.findByText(/Job discovery has not started yet/)).toBeTruthy();
    expect(screen.getByText('No jobs are listed on this page yet.')).toBeTruthy();
    expect(screen.queryByText('No jobs found on this page.')).toBeNull();
  });

  it('presents the recommendation and shows a decision conflict beside the form', async () => {
    loginToken = `header.${btoa(JSON.stringify({ scope: 'rung.user rung.arbiter' }))}.signature`;
    stellar.connectWallet.mockResolvedValue(arbiter);
    const originalFetch = globalThis.fetch;
    const digest = 'a'.repeat(64);
    let allowDecision = false;
    globalThis.fetch = vi.fn(async (url, options = {}) => {
      const path = new URL(url).pathname;
      if (path === '/support/disputes/3/0') return json({
        chain: { index: 0 }, metadata: { milestoneTitle: 'Draft', acceptanceCriteria: 'Deliver draft' },
        statements: [], evidence: [{ id: 'evidence-1', hash: digest, onChain: true }],
        recommendationStatus: 'CURRENT', recommendation: {
          recommendation: 'split', splitBpsToFreelancer: 6000,
          reasoning: 'The draft was partially delivered.', citedEvidence: [digest], confidence: 0.85,
          flags: ['The client statement is missing.'],
        },
      });
      if (path === '/support/disputes/3/0/decision') return allowDecision
        ? json({ id: 'decision-1', status: 'RECORDED_NOT_SUBMITTED' }, 201)
        : json({ detail: 'The evidence window is still open.' }, 409);
      return originalFetch(url, options);
    });
    await connect();
    fireEvent.click(screen.getByRole('button', { name: 'Dispute review' }));
    fireEvent.change(screen.getByLabelText('Job ID'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Open dispute' }));
    expect(await screen.findByText('Split the funds')).toBeTruthy();
    expect(screen.getByText('85%')).toBeTruthy();
    expect(screen.getByText('60%')).toBeTruthy();
    expect(screen.getByText('40%')).toBeTruthy();
    expect(screen.getByText('The draft was partially delivered.')).toBeTruthy();
    expect(screen.getByText('The client statement is missing.')).toBeTruthy();
    expect(screen.getByText('Evidence 1')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Reviewed the evidence.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Record decision' }));
    expect((await screen.findByRole('alert')).textContent).toContain('The evidence window is still open.');
    expect(screen.getByLabelText('Reason').value).toBe('Reviewed the evidence.');
    allowDecision = true;
    fireEvent.click(screen.getByRole('button', { name: 'Record decision' }));
    await screen.findByText('Human decision recorded. No funds have moved.');
    expect(screen.getByLabelText('Reason').value).toBe('');
  });
});
