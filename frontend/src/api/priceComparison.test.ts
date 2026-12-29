import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { getProductPriceComparison } from './catalogue';
import { decodePriceComparison } from './decoders';
import {
  AS_OF, comparison, eligibleOffer, noObservationOffer, observedPrice, oneOffer,
} from '../test/priceComparisonFixtures';
import type { PriceExclusionReason } from './types';

const fetchMock = vi.fn<typeof fetch>();
function reply(value: unknown, status = 200) {
  fetchMock.mockResolvedValueOnce(new Response(JSON.stringify(value), {
    status, headers: { 'Content-Type': 'application/json' },
  }));
}
beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(() => { vi.unstubAllGlobals(); });

describe('stored price comparison API', () => {
  it('uses the relative GET endpoint without query parameters and passes cancellation', async () => {
    const controller = new AbortController();
    reply(comparison({ productId: 7 }));
    expect(await getProductPriceComparison(7, controller.signal)).toEqual(comparison({ productId: 7 }));
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock).toHaveBeenCalledWith('/api/products/7/prices', {
      method: 'GET', headers: { Accept: 'application/json' },
      credentials: 'same-origin', signal: controller.signal,
    });
  });
  it.each([0, -1, 1.5, NaN, Infinity, Number.MAX_SAFE_INTEGER + 1])(
    'rejects invalid ID %s before fetching', async id => {
      await expect(getProductPriceComparison(id)).rejects.toMatchObject({ kind: 'validation' });
      expect(fetchMock).not.toHaveBeenCalled();
    },
  );
  it('accepts a complete empty comparison', async () => {
    reply(comparison());
    expect(await getProductPriceComparison(1)).toEqual(comparison());
  });
  it('preserves the known not-found envelope without raw messages', async () => {
    reply({ code: 'PRODUCT_NOT_FOUND', message: 'raw diagnostic' }, 404);
    await expect(getProductPriceComparison(1)).rejects.toMatchObject({
      kind: 'http', status: 404, code: 'PRODUCT_NOT_FOUND', message: 'Catalogue HTTP error',
    });
  });
  it('preserves the comparison-too-large code rather than returning a partial minimum', async () => {
    reply({ code: 'COMPARISON_TOO_LARGE', message: 'raw diagnostic' }, 409);
    await expect(getProductPriceComparison(1)).rejects.toMatchObject({
      kind: 'http', status: 409, code: 'COMPARISON_TOO_LARGE', message: 'Catalogue HTTP error',
    });
  });
  it('does not expose an unknown backend code', async () => {
    reply({ code: 'PRIVATE_DIAGNOSTIC', message: 'secret' }, 500);
    await expect(getProductPriceComparison(1)).rejects.toMatchObject({
      kind: 'http', status: 500, code: undefined,
    });
  });
  it('classifies a network failure', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('internal network error'));
    await expect(getProductPriceComparison(1)).rejects.toMatchObject({ kind: 'network' });
  });
  it('rejects invalid JSON', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>unexpected</html>'));
    await expect(getProductPriceComparison(1)).rejects.toMatchObject({ kind: 'invalid-response' });
  });
  it('propagates cancellation during fetch', async () => {
    const error = new DOMException('Aborted', 'AbortError');
    fetchMock.mockRejectedValueOnce(error);
    await expect(getProductPriceComparison(1)).rejects.toBe(error);
  });
  it('propagates cancellation during response decoding', async () => {
    const error = new DOMException('Aborted', 'AbortError');
    const response = new Response(null);
    vi.spyOn(response, 'json').mockRejectedValueOnce(error);
    fetchMock.mockResolvedValueOnce(response);
    await expect(getProductPriceComparison(1)).rejects.toBe(error);
  });
});

describe('comparison decoding', () => {
  it('preserves decimal amounts and sub-second verification timestamps', () => {
    const sample = oneOffer();
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves an explicitly observed zero independently of null optional amounts', () => {
    const sample = oneOffer(eligibleOffer({
      comparableSellingPrice: 0,
      observedPrice: observedPrice({ sellingPrice: 0, depositAmount: null }),
    }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves ties, distinct listings at the same retailer and backend order', () => {
    const offers = [
      eligibleOffer(), eligibleOffer({ listingId: 11 }),
      noObservationOffer(),
    ];
    const sample = comparison({
      offers, totalListings: 3, comparableOfferCount: 2, lowestComparableSellingPrice: 1.2345,
    });
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('does not substitute loyalty, regular, deposit or unit prices for missing selling price', () => {
    const sample = oneOffer(eligibleOffer({
      comparable: false, comparableSellingPrice: null, reasons: ['MISSING_SELLING_PRICE'],
      observedPrice: observedPrice({
        sellingPrice: null, regularPrice: 3, loyaltyPrice: 0.4, unitPrice: 1, depositAmount: 0.1,
      }),
    }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves partial coverage without inferring an exclusion', () => {
    const sample = oneOffer(eligibleOffer({ observedPrice: observedPrice({ partialCoverage: true }) }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves lower stale observed prices without including them in the comparison summary', () => {
    const offers = [
      eligibleOffer(),
      eligibleOffer({
        listingId: 11, comparable: false, comparableSellingPrice: null,
        freshness: 'STALE', reasons: ['STALE'],
        observedPrice: observedPrice({ sellingPrice: 0.5 }),
      }),
    ];
    const sample = comparison({
      offers, totalListings: 2, comparableOfferCount: 1, lowestComparableSellingPrice: 1.2345,
    });
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it.each(['NO_OBSERVATION', 'IDENTITY_UNCONFIRMED', 'IDENTITY_MISMATCH'] as PriceExclusionReason[])(
    'preserves suppression for %s', reason => {
      const sample = oneOffer(noObservationOffer({ reasons: [reason] }));
      expect(decodePriceComparison(sample, 1)).toEqual(sample);
    },
  );
  it('retains backend reasons and does not infer a comparison from freshness alone', () => {
    const sample = oneOffer(eligibleOffer({
      comparable: false, comparableSellingPrice: null,
      reasons: ['PACKAGE_CONTEXT_UNKNOWN', 'PROMOTION_TERMS_UNCONFIRMED'],
      observedPrice: observedPrice({
        packCount: null, quantity: null, quantityUnit: null,
        promotionDescription: 'Näidistingimus', promotionStartAt: AS_OF, partialCoverage: true,
      }),
    }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves an unsupported price basis and currency as excluded context', () => {
    const sample = oneOffer(eligibleOffer({
      comparable: false, comparableSellingPrice: null,
      reasons: ['UNSUPPORTED_PRICE_BASIS', 'UNSUPPORTED_CURRENCY'],
      observedPrice: observedPrice({ priceBasis: 'KG', currency: 'USD' }),
    }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('preserves an explicitly invalid observed amount only as excluded context', () => {
    const sample = oneOffer(eligibleOffer({
      comparable: false, comparableSellingPrice: null,
      reasons: ['INVALID_SELLING_PRICE'], observedPrice: observedPrice({ sellingPrice: -1 }),
    }));
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
  it('does not expose additional internal fields', () => {
    const offer = eligibleOffer();
    expect(decodePriceComparison({
      ...oneOffer(), secret: 'internal',
      offers: [{ ...offer, secret: 'internal', retailer: { ...offer.retailer, secret: 'internal' } }],
    }, 1)).toEqual(oneOffer());
  });
  it('accepts the exact 500-listing cap and maximum configured freshness window', () => {
    const offers = Array.from({ length: 500 }, (_, i) => noObservationOffer({ listingId: i + 1 }));
    const sample = comparison({ totalListings: 500, offers, maxAgeSeconds: 2_592_000 });
    expect(decodePriceComparison(sample, 1)).toEqual(sample);
  });
});

const invalidEnvelopes: [string, unknown][] = [
  ['null', null],
  ['array', []],
  ['unexpected product', comparison({ productId: 2 })],
  ['unsafe ID', comparison({ productId: Number.MAX_SAFE_INTEGER + 1 })],
  ['wrong currency', { ...comparison(), currency: 'USD' }],
  ['missing asOf', { ...comparison(), asOf: undefined }],
  ['impossible date', comparison({ asOf: '2026-02-31T12:00:00Z' })],
  ['date without zone', comparison({ asOf: '2026-12-29T11:00:00' })],
  ['wrong UTC offset', comparison({ asOf: '2026-12-29T11:00:00+02:00' })],
  ['invalid age', comparison({ maxAgeSeconds: 0 })],
  ['non-minute age', comparison({ maxAgeSeconds: 61 })],
  ['excessive age', comparison({ maxAgeSeconds: 2_592_060 })],
  ['negative count', comparison({ totalListings: -1 })],
  ['incomplete set', comparison({ totalListings: 1 })],
  ['cap exceeded', comparison({
    totalListings: 501, offers: Array.from({ length: 501 }, (_, i) => noObservationOffer({ listingId: i + 1 })),
  })],
  ['offers not array', { ...comparison(), offers: {} }],
  ['count inconsistent', { ...oneOffer(), comparableOfferCount: 0 }],
  ['minimum inconsistent', { ...oneOffer(), lowestComparableSellingPrice: 2 }],
  ['minimum invented', comparison({ lowestComparableSellingPrice: 0 })],
  ['duplicate listing', comparison({
    totalListings: 2, comparableOfferCount: 2, lowestComparableSellingPrice: 1.2345,
    offers: [eligibleOffer(), eligibleOffer()],
  })],
];
const invalidOffers: [string, Record<string, unknown>][] = [
  ['unsafe listing ID', { listingId: Number.MAX_SAFE_INTEGER + 1 }],
  ['invalid retailer', { retailer: { id: 2, name: 'Example' } }],
  ['invalid URL field type', { productUrl: 3 }],
  ['invalid seen timestamp', { listingLastSeenAt: 'yesterday' }],
  ['invalid freshness', { freshness: 'CURRENT' }],
  ['inconsistent freshness', { freshness: 'STALE' }],
  ['invalid comparable flag', { comparable: 'true' }],
  ['missing comparable amount', { comparableSellingPrice: null }],
  ['string amount', { comparableSellingPrice: '1.2345' }],
  ['negative amount', { comparableSellingPrice: -1 }],
  ['too much precision', { comparableSellingPrice: 1.23456 }],
  ['outside decimal range', { comparableSellingPrice: 100_000_000 }],
  ['non-finite amount', { comparableSellingPrice: Infinity }],
  ['inconsistent observed amount', { observedPrice: observedPrice({ sellingPrice: 2 }) }],
  ['unknown exclusion', { reasons: ['UNRECOGNIZED'] }],
  ['comparable with reason', { reasons: ['STALE'] }],
  ['duplicate reasons', { reasons: ['STALE', 'STALE'] }],
  ['non-comparable without reason', { comparable: false, comparableSellingPrice: null }],
  ['non-comparable with amount', { comparable: false, reasons: ['STALE'] }],
  ['missing observed object', { observedPrice: null }],
  ['bad observed enum', { observedPrice: { ...observedPrice(), availability: 'AVAILABLE' } }],
  ['bad basis', { observedPrice: { ...observedPrice(), priceBasis: 'BOTTLE' } }],
  ['bad coverage', { observedPrice: { ...observedPrice(), partialCoverage: 'false' } }],
  ['bad quantity', { observedPrice: { ...observedPrice(), quantity: 0 } }],
  ['bad unit', { observedPrice: { ...observedPrice(), unitPriceUnit: 'ML' } }],
  ['bad packCount', { observedPrice: { ...observedPrice(), packCount: 0 } }],
  ['invalid deposit', { observedPrice: { ...observedPrice(), depositAmount: -0.1 } }],
  ['missing null field', { observedPrice: { ...observedPrice(), regularPrice: undefined } }],
];
describe('malformed response safety', () => {
  it.each(invalidEnvelopes)('rejects envelope: %s', (_, body) => {
    expect(() => decodePriceComparison(body, 1)).toThrow(expect.objectContaining({ kind: 'invalid-response' }));
  });
  it.each(invalidOffers)('rejects offer: %s', (_, patch) => {
    expect(() => decodePriceComparison({ ...oneOffer(), offers: [{ ...eligibleOffer(), ...patch }] }, 1))
      .toThrow(expect.objectContaining({ kind: 'invalid-response' }));
  });
  it('rejects leaked data from an unconfirmed identity', () => {
    const bad = oneOffer(noObservationOffer({
      reasons: ['IDENTITY_UNCONFIRMED'], observedPrice: observedPrice(),
    }));
    expect(() => decodePriceComparison(bad, 1)).toThrow(expect.objectContaining({ kind: 'invalid-response' }));
  });
  it('rejects leaked verification timestamps for a suppressed observation', () => {
    const bad = oneOffer(noObservationOffer({ lastVerifiedAt: AS_OF }));
    expect(() => decodePriceComparison(bad, 1)).toThrow(expect.objectContaining({ kind: 'invalid-response' }));
  });
});
