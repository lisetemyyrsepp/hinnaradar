import { describe, expect, it } from 'vitest';
import type { QuantityUnit } from '../api/types';
import { formatProductQuantity, safeProductImageUrl } from './productPresentation';

describe('product quantity presentation', () => {
  const valid: [number, QuantityUnit, string][] = [
    [0.4, 'KG', '400 g'],
    [0.1255, 'KG', '125,5 g'],
    [0.0001, 'KG', '0,1 g'],
    [1, 'KG', '1 kg'],
    [1.25, 'KG', '1,25 kg'],
    [0.33, 'L', '330 ml'],
    [0.9999, 'L', '999,9 ml'],
    [1, 'L', '1 l'],
    [1.5, 'L', '1,5 l'],
    [6, 'PCS', '6 tk'],
  ];

  it.each(valid)('formats the stored quantity %s %s', (amount, unit, expected) => {
    expect(formatProductQuantity(amount, unit)).toBe(expected);
  });

  const unknownCases: [number | null, QuantityUnit | null][] = [
    [null, null], [null, 'KG'], [1, null], [0, 'KG'], [-1, 'L'],
    [Infinity, 'PCS'], [NaN, 'KG'],
  ];

  it.each(unknownCases)('does not present an unknown or invalid quantity (%s %s)', (amount, unit) => {
    expect(formatProductQuantity(amount, unit)).toBeNull();
  });
});

describe('product image URL policy', () => {
  it.each([
    'https://cdn.example.test/product.jpg',
    'https://images.example.test/cat/%C3%B5un.png?v=2',
    'https://sub.domain.example.test/image.webp',
    'https://cdn.example.test:443/image.jpg',
    '  https://cdn.example.test/image.jpg  ',
  ])('allows an absolute HTTPS image URL: %s', url => {
    expect(safeProductImageUrl(url)).toBe(new URL(url.trim()).href);
  });

  it.each([
    null,
    '',
    'http://example.test/a.jpg',
    '//example.test/a.jpg',
    '/images/a.jpg',
    'javascript:alert(1)',
    'data:image/png;base64,abc',
    'blob:https://example.test/abc',
    'file:///C:/image.jpg',
    'https://user@example.test/a.jpg',
    'https://user:password@example.test/a.jpg',
    'https://cdn.example.test:8443/a.jpg',
    'https://localhost/a.jpg',
    'https://box.localhost/a.jpg',
    'https://server.local/a.jpg',
    'https://server.internal/a.jpg',
    'https://127.0.0.1/a.jpg',
    'https://2130706433/a.jpg',
    'https://[::1]/a.jpg',
    'https://example.test/a b.jpg',
    'https://example.test/a\nb.jpg',
    'https://example.test\\a.jpg',
    'https://',
  ])('rejects an unsafe or unsupported image URL: %s', url => {
    expect(safeProductImageUrl(url)).toBeNull();
  });
});
