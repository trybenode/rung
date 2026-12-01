import { BASE_FEE, Contract, Networks, TransactionBuilder, scValToNative, rpc } from '@stellar/stellar-sdk';
import { getAddress, getNetworkDetails, isConnected, requestAccess, signMessage, signTransaction } from '@stellar/freighter-api';
import { normalizeSignature } from './wire.mjs';
export { address, amounts, hash, id, terms } from './wire.mjs';

export const NETWORK = Networks.TESTNET;
const rpcUrl = process.env.NEXT_PUBLIC_STELLAR_RPC_URL || 'https://soroban-testnet.stellar.org';
const contractId = process.env.NEXT_PUBLIC_ESCROW_CONTRACT_ID || '';

function walletError(result) {
  if (result.error) throw new Error(typeof result.error === 'string' ? result.error : result.error.message || 'Wallet request failed');
  return result;
}
async function withTimeout(action, ms, message) {
  let timer;
  try {
    return await Promise.race([
      Promise.resolve().then(action),
      new Promise((_, reject) => { timer = setTimeout(() => reject(new Error(message)), ms); }),
    ]);
  } finally { clearTimeout(timer); }
}
function contractWindowMessage(method, error) {
  const code = String(error?.message || error).match(/Error\(Contract,\s*#(9|10)\)/)?.[1];
  if (code === '9') {
    return {
      claim_after_window: 'The review period is still open. Auto-release is available after it ends.',
      resolve_dispute: 'The evidence window is still open. The arbiter can submit a decision after it ends.',
      arbiter_timeout: 'The arbiter decision window is still open. The fallback split is available after it ends.',
      reclaim_inactive: 'The inactivity period has not elapsed. Reclaim is available after it ends.',
    }[method] || 'This action is not available until its time window has ended.';
  }
  if (code === '10') {
    return {
      raise_dispute: 'The review period has ended, so a dispute can no longer be opened.',
      add_evidence: 'The evidence window has ended, so no more evidence can be added.',
    }[method] || 'This action is no longer available because its time window has ended.';
  }
  return null;
}
export async function checkWallet(expectedAddress) {
  const available = walletError(await withTimeout(isConnected, 5000, 'Freighter did not respond. Install or enable the extension, then refresh the page.'));
  if (!available.isConnected) throw new Error('Freighter was not detected. Install or enable the browser extension, then refresh the page.');
  const account = walletError(await withTimeout(expectedAddress ? getAddress : requestAccess, expectedAddress ? 10000 : 60000,
    'Freighter did not respond. Open the extension, unlock it, and approve the request, then try again.')).address;
  if (!account) throw new Error('Freighter did not return an address. Unlock it and reconnect.');
  if (expectedAddress && account !== expectedAddress) throw new Error('The wallet account changed. Reconnect before continuing.');
  const network = walletError(await withTimeout(getNetworkDetails, 10000, 'Freighter did not return its network. Open the extension and try again.'));
  if (network.networkPassphrase !== NETWORK) throw new Error('Switch Freighter to Stellar testnet before continuing.');
  return account;
}
export async function connectWallet() { return checkWallet(); }
export async function signChallenge(message, address) {
  await checkWallet(address);
  const signed = walletError(await withTimeout(() => signMessage(message, { address, networkPassphrase: NETWORK }), 60000,
    'The sign-in request timed out. Open Freighter and approve the message, then try again.'));
  if (!signed.signedMessage || signed.signerAddress !== address) throw new Error('Wallet did not sign as the connected account.');
  return normalizeSignature(signed.signedMessage);
}
export async function invoke(wallet, method, args, onStatus = () => {}) {
  if (!contractId) throw new Error('Set NEXT_PUBLIC_ESCROW_CONTRACT_ID for the deployed testnet contract.');
  const url = new URL(rpcUrl);
  if (url.protocol !== 'https:' && !['localhost', '127.0.0.1'].includes(url.hostname)) throw new Error('Stellar RPC must use HTTPS.');
  await checkWallet(wallet);
  const server = new rpc.Server(rpcUrl, { allowHttp: url.protocol === 'http:' });
  const network = await server.getNetwork();
  if (network.passphrase !== NETWORK) throw new Error('RPC is not connected to Stellar testnet.');
  const account = await server.getAccount(wallet);
  const tx = new TransactionBuilder(account, { fee: BASE_FEE, networkPassphrase: NETWORK }).addOperation(new Contract(contractId).call(method, ...args)).setTimeout(120).build();
  onStatus('Preparing transaction…');
  let prepared;
  try {
    prepared = await server.prepareTransaction(tx);
  } catch (error) {
    const message = contractWindowMessage(method, error);
    if (message) throw new Error(message, { cause: error });
    throw error;
  }
  const signed = walletError(await signTransaction(prepared.toXDR(), { address: wallet, networkPassphrase: NETWORK }));
  if (!signed.signedTxXdr || signed.signerAddress !== wallet) throw new Error('Wallet did not sign as the connected account.');
  const signedTx = TransactionBuilder.fromXDR(signed.signedTxXdr, NETWORK);
  const txHash = Array.from(signedTx.hash(), (byte) => byte.toString(16).padStart(2, '0')).join('');
  const unknown = () => new Error(`Transaction outcome is unknown: ${txHash}. Check the hash before retrying.`);
  let result;
  try { result = await server.sendTransaction(signedTx); } catch { throw unknown(); }
  if (result.hash && result.hash !== txHash) throw unknown();
  if (!['PENDING', 'DUPLICATE'].includes(result.status)) throw new Error(`Transaction rejected: ${result.status} (${txHash})`);
  onStatus(`Submitted ${txHash}; awaiting confirmation…`);
  for (let attempt = 0; attempt < 30; attempt++) {
    let status;
    try { status = await server.getTransaction(txHash); } catch { throw unknown(); }
    if (status.status === 'SUCCESS') return { hash: txHash, value: status.returnValue ? scValToNative(status.returnValue) : null };
    if (status.status === 'FAILED') throw new Error(`Transaction failed: ${txHash}`);
    await new Promise((resolve) => setTimeout(resolve, 2000));
  }
  throw unknown();
}
