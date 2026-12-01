import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const wallet = vi.hoisted(() => ({
  isConnected: vi.fn(), requestAccess: vi.fn(), getAddress: vi.fn(),
  getNetworkDetails: vi.fn(), signMessage: vi.fn(), signTransaction: vi.fn(),
}));
vi.mock('@stellar/freighter-api', () => wallet);
import { checkWallet, connectWallet, NETWORK } from '../src/lib/stellar';

beforeEach(() => {
  vi.clearAllMocks();
  wallet.isConnected.mockResolvedValue({ isConnected: true });
  wallet.requestAccess.mockResolvedValue({ address: 'GTEST' });
  wallet.getAddress.mockResolvedValue({ address: 'GTEST' });
  wallet.getNetworkDetails.mockResolvedValue({ networkPassphrase: NETWORK });
});
afterEach(() => vi.useRealTimers());

describe('Freighter connection', () => {
  it('requests access before checking the network', async () => {
    await expect(connectWallet()).resolves.toBe('GTEST');
    expect(wallet.requestAccess.mock.invocationCallOrder[0]).toBeLessThan(wallet.getNetworkDetails.mock.invocationCallOrder[0]);
  });
  it('explains when the extension is missing', async () => {
    wallet.isConnected.mockResolvedValue({ isConnected: false });
    await expect(connectWallet()).rejects.toThrow(/not detected/i);
    expect(wallet.requestAccess).not.toHaveBeenCalled();
  });
  it('stops waiting when the extension does not respond', async () => {
    vi.useFakeTimers();
    wallet.isConnected.mockReturnValue(new Promise(() => {}));
    const result = expect(connectWallet()).rejects.toThrow(/did not respond/i);
    await vi.advanceTimersByTimeAsync(5000);
    await result;
  });
  it('reports a rejected request or incorrect network', async () => {
    wallet.requestAccess.mockResolvedValueOnce({ error: 'User declined' });
    await expect(connectWallet()).rejects.toThrow('User declined');
    wallet.getNetworkDetails.mockResolvedValueOnce({ networkPassphrase: 'wrong network' });
    await expect(connectWallet()).rejects.toThrow(/switch freighter to stellar testnet/i);
  });
  it('detects account changes without requesting access again', async () => {
    wallet.getAddress.mockResolvedValue({ address: 'GOTHER' });
    await expect(checkWallet('GTEST')).rejects.toThrow(/account changed/i);
    expect(wallet.requestAccess).not.toHaveBeenCalled();
  });
});
