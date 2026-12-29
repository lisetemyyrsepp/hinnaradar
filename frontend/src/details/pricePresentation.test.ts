import { describe, expect, it } from 'vitest';
import {
  availabilityLabels, exclusionLabels, formatFreshnessWindow, formatMoney,
  formatObservedAmount, formatPriceTime, formatUnitPrice, freshnessLabels,
  hasIdentityExclusion, isLowestEligibleOffer,
} from './pricePresentation';
import { eligibleOffer, noObservationOffer, observedPrice } from '../test/priceComparisonFixtures';

describe('price and quantity presentation without invented values', () => {
  it.each([
    [0, '0,00\u00a0€'], [1.2, '1,20\u00a0€'], [1.2345, '1,2345\u00a0€'],
    [1.001, '1,001\u00a0€'], [0.0001, '0,0001\u00a0€'],
  ] as const)('preserves stored amount %s', (value, expected) => {
    expect(formatMoney(value, 'EUR')).toBe(expected);
  });
  it.each([null, -1, NaN, Infinity])('does not present invalid or missing amount %s', amount => {
    expect(formatMoney(amount, 'EUR')).toBeNull();
  });
  it.each([null, '', 'not currency', '€', 'EUR\n', 'eur'])(
    'does not invent a currency for %s', currency => {
      expect(formatMoney(1, currency)).toBeNull();
    },
  );
  it('does not convert a different observed currency to EUR', () => {
    expect(formatMoney(1.25, 'USD')).toBe('1,25\u00a0USD');
  });
  it.each([
    ['PACKAGE', '1,25\u00a0€'], ['KG', '1,25\u00a0€ / kg'], ['L', '1,25\u00a0€ / l'],
    ['PCS', '1,25\u00a0€ / tk'], ['UNKNOWN', '1,25\u00a0€ (hinna alus teadmata)'],
  ] as const)('preserves the observed basis %s', (basis, expected) => {
    expect(formatObservedAmount(1.25, 'EUR', basis)).toBe(expected);
  });
  it.each([
    ['KG', '1,25\u00a0€ / kg'], ['L', '1,25\u00a0€ / l'], ['PCS', '1,25\u00a0€ / tk'],
    [null, null],
  ] as const)('requires an explicit unit for unit price %s', (unit, expected) => {
    expect(formatUnitPrice(1.25, 'EUR', unit)).toBe(expected);
  });
  it('does not substitute any other monetary field for a missing unit price', () => {
    expect(formatUnitPrice(null, 'EUR', 'L')).toBeNull();
  });
  it('formats timestamps using Tallinn local time in winter and summer', () => {
    expect(formatPriceTime('2026-12-29T11:00:00Z')).toContain('13:00:00');
    expect(formatPriceTime('2026-07-29T11:00:00Z')).toContain('14:00:00');
  });
  it('keeps absent or invalid timestamps unknown', () => {
    expect(formatPriceTime(null)).toBeNull();
    expect(formatPriceTime('invalid')).toBeNull();
  });
  it.each([[60, '1 min'], [3600, '1 h'], [3660, '1 h 1 min'], [86400, '24 h'], [2592000, '720 h']] as const)(
    'formats the backend freshness window %s', (seconds, expected) => {
      expect(formatFreshnessWindow(seconds)).toBe(expected);
    },
  );
});

describe('authoritative comparison and reason labels', () => {
  it('highlights every eligible tie at the exact minimum', () => {
    expect(isLowestEligibleOffer(eligibleOffer(), 1.2345)).toBe(true);
    expect(isLowestEligibleOffer(eligibleOffer({ listingId: 11 }), 1.2345)).toBe(true);
    expect(isLowestEligibleOffer(eligibleOffer(), 1.23)).toBe(false);
  });
  it('honors explicit zero', () => {
    expect(isLowestEligibleOffer(eligibleOffer({ comparableSellingPrice: 0 }), 0)).toBe(true);
  });
  it('never promotes an ineligible or absent amount', () => {
    expect(isLowestEligibleOffer(eligibleOffer({
      comparable: false, comparableSellingPrice: null, observedPrice: observedPrice({ sellingPrice: 0.4 }),
    }), 0.4)).toBe(false);
    expect(isLowestEligibleOffer(noObservationOffer(), null)).toBe(false);
    expect(isLowestEligibleOffer(eligibleOffer(), null)).toBe(false);
  });
  it('suppresses links for unconfirmed and mismatched historical identity', () => {
    expect(hasIdentityExclusion(noObservationOffer({ reasons: ['IDENTITY_MISMATCH'] }))).toBe(true);
    expect(hasIdentityExclusion(noObservationOffer({ reasons: ['IDENTITY_UNCONFIRMED'] }))).toBe(true);
    expect(hasIdentityExclusion(noObservationOffer())).toBe(false);
  });
  it('has a user-readable translation for every documented reason and status', () => {
    expect(Object.keys(exclusionLabels)).toHaveLength(17);
    expect(Object.keys(freshnessLabels)).toHaveLength(3);
    expect(Object.keys(availabilityLabels)).toHaveLength(4);
    for (const [code, label] of Object.entries(exclusionLabels)) {
      expect(label.length).toBeGreaterThan(0);
      expect(label).not.toBe(code);
    }
  });
});
