import type { ObservedRetailerPrice, ProductPriceComparison, RetailerPriceOffer } from '../api/types';

// Synthetic test data only; not live retailer prices.
export const AS_OF = '2026-12-29T11:00:00Z';
export const VERIFIED_AT = '2026-12-29T10:00:00.123456Z';
export const OBSERVED_AT = '2026-12-28T15:00:00Z';

export function observedPrice(overrides: Partial<ObservedRetailerPrice> = {}): ObservedRetailerPrice {
  return {
    quantity: 1, quantityUnit: 'L', packCount: 1, priceBasis: 'PACKAGE',
    sellingPrice: 1.2345, regularPrice: null, loyaltyPrice: null, currency: 'EUR',
    unitPrice: 1.2345, unitPriceUnit: 'L', depositAmount: null, availability: 'IN_STOCK',
    promotionDescription: null, promotionStartAt: null, promotionEndAt: null, partialCoverage: false,
    ...overrides,
  };
}

export function eligibleOffer(overrides: Partial<RetailerPriceOffer> = {}): RetailerPriceOffer {
  return {
    listingId: 10, retailer: { id: 2, code: 'example', name: 'Näidispood' },
    productUrl: 'https://example.com/product/10', listingLastSeenAt: VERIFIED_AT,
    observedAt: OBSERVED_AT, lastVerifiedAt: VERIFIED_AT, freshness: 'FRESH',
    comparable: true, comparableSellingPrice: 1.2345, reasons: [],
    observedPrice: observedPrice(),
    ...overrides,
  };
}

export function noObservationOffer(overrides: Partial<RetailerPriceOffer> = {}): RetailerPriceOffer {
  return eligibleOffer({
    listingId: 12, observedAt: null, lastVerifiedAt: null, freshness: 'UNKNOWN',
    comparable: false, comparableSellingPrice: null, reasons: ['NO_OBSERVATION'],
    observedPrice: null, ...overrides,
  });
}

export function comparison(overrides: Partial<ProductPriceComparison> = {}): ProductPriceComparison {
  return {
    productId: 1, asOf: AS_OF, maxAgeSeconds: 86400, currency: 'EUR',
    totalListings: 0, comparableOfferCount: 0, lowestComparableSellingPrice: null,
    offers: [], ...overrides,
  };
}

export function oneOffer(offer = eligibleOffer()): ProductPriceComparison {
  return comparison({
    totalListings: 1, comparableOfferCount: offer.comparable ? 1 : 0,
    lowestComparableSellingPrice: offer.comparableSellingPrice, offers: [offer],
  });
}
