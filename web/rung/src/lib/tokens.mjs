import { StrKey } from '@stellar/stellar-sdk';

// Stellar testnet native asset contract, verified against `stellar contract id asset`.
export const APPROVED_TOKENS = Object.freeze([
  Object.freeze({ name: 'Stellar Lumens', symbol: 'XLM', network: 'testnet', decimals: 7,
    address: 'CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC' }),
]);
const MAX_I128 = (1n << 127n) - 1n;

export function configuredToken(address) {
  return APPROVED_TOKENS.find((token) => token.address === address && token.network === 'testnet' && StrKey.isValidContract(address)) || null;
}
export function validArbiter(address) { return StrKey.isValidEd25519PublicKey(address); }
export function parseTokenAmount(value, decimals, label = 'Amount', allowZero = false) {
  const text = String(value).trim();
  if (!Number.isInteger(decimals) || decimals < 0 || decimals > 18 || !/^\d+(?:\.\d+)?$/.test(text))
    throw new Error(`${label} must be a valid token amount.`);
  const [whole, fraction = ''] = text.split('.');
  if (fraction.length > decimals) throw new Error(`${label} supports at most ${decimals} decimal places.`);
  const units = BigInt(whole) * 10n ** BigInt(decimals) + BigInt((fraction.padEnd(decimals, '0') || '0'));
  if (units > MAX_I128 || (!allowZero && units === 0n)) throw new Error(`${label} is outside the allowed range.`);
  return units;
}
export function formatTokenAmount(value, decimals) {
  if (!/^\d+$/.test(String(value))) return String(value);
  const units = BigInt(value), factor = 10n ** BigInt(decimals);
  const fraction = (units % factor).toString().padStart(decimals, '0').replace(/0+$/, '');
  return `${units / factor}${fraction ? `.${fraction}` : ''}`;
}
export function sumTokenAmounts(values) {
  const sum = values.reduce((total, value) => total + value, 0n);
  if (sum > MAX_I128) throw new Error('The total exceeds the contract limit.');
  return sum;
}
