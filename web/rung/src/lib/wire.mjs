import { Address, nativeToScVal, xdr } from '@stellar/stellar-sdk';

export function normalizeSignature(value) {
  if (typeof value === 'string') {
    if (/^[0-9a-fA-F]{128}$/.test(value)) return btoa(String.fromCharCode(...value.match(/../g).map((part) => parseInt(part, 16))));
    try { if (atob(value).length === 64) return value; } catch { /* invalid encoding */ }
    throw new Error('Wallet returned an invalid message signature.');
  }
  if (!value || value.length !== 64) throw new Error('Wallet returned an invalid message signature.');
  return btoa(String.fromCharCode(...value));
}
export const id = (value) => nativeToScVal(Number(value), { type: 'u32' });
export const address = (value) => Address.fromString(value).toScVal();
export const hash = (hex) => {
  if (!/^[0-9a-f]{64}$/.test(hex)) throw new Error('Evidence hash must contain 64 lowercase hex characters.');
  return nativeToScVal(Uint8Array.from(hex.match(/../g), (part) => parseInt(part, 16)));
};
export const amounts = (values) => xdr.ScVal.scvVec(values.map((value) => nativeToScVal(BigInt(value), { type: 'i128' })));
export function terms(values) {
  const entries = Object.entries(values).sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0).map(([key, value]) =>
    new xdr.ScMapEntry({ key: nativeToScVal(key, { type: 'symbol' }), val: nativeToScVal(BigInt(value), { type: key === 'arbiter_fee' ? 'i128' : 'u64' }) }));
  return xdr.ScVal.scvMap(entries);
}
