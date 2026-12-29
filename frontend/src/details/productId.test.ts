import { describe, expect, it } from 'vitest';
import { parseProductId } from './productId';

describe('product detail route IDs', () => {
  it.each([
    ['1', 1], ['42', 42], ['00012', 12],
    [String(Number.MAX_SAFE_INTEGER), Number.MAX_SAFE_INTEGER],
  ] as const)('accepts a safe decimal product ID %s', (raw, id) => {
    expect(parseProductId(raw)).toBe(id);
  });
  it.each([
    undefined, '', '0', '000', '-1', '+1', '1.0', '1e2', 'NaN', 'Infinity',
    ' 1', '1 ', '1\n', '1\t', '1/2', '1?x=y', '１２', String(Number.MAX_SAFE_INTEGER + 1),
  ])('rejects invalid ID %s', raw => {
    expect(parseProductId(raw)).toBeNull();
  });
});
