import { ApiError } from './errors';
import type {
  BrandSummary, CategoryOption, CategorySummary, Page, ProductDetails,
  ProductSummary, QuantityUnit, ObservedRetailerPrice, PriceExclusionReason,
  ProductPriceComparison, RetailerPriceOffer,
} from './types';

type JsonObject = Record<string, unknown>;

function invalid(field: string): never {
  throw new ApiError('invalid-response', 'Invalid catalogue response: ' + field);
}

function object(value: unknown): JsonObject {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    return invalid('object');
  }
  return value as JsonObject;
}

function text(value: unknown, field: string): string {
  return typeof value === 'string' ? value : invalid(field);
}

function nullableText(value: unknown, field: string): string | null {
  return value === null ? null : text(value, field);
}

function integer(value: unknown, field: string, min: number): number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= min
    ? value : invalid(field);
}

function bool(value: unknown, field: string): boolean {
  return typeof value === 'boolean' ? value : invalid(field);
}

function quantity(value: unknown): number | null {
  return value === null ||
    (typeof value === 'number' && Number.isFinite(value) && value > 0)
    ? value : invalid('quantity');
}

function unit(value: unknown): QuantityUnit | null {
  return value === null || value === 'KG' || value === 'L' || value === 'PCS'
    ? value : invalid('quantityUnit');
}

export function decodeBrand(value: unknown): BrandSummary {
  const x = object(value);
  return { id: integer(x.id, 'brand.id', 1), name: text(x.name, 'brand.name') };
}

function decodeCategory(value: unknown): CategorySummary {
  const x = object(value);
  return {
    id: integer(x.id, 'category.id', 1),
    name: text(x.name, 'category.name'),
    slug: text(x.slug, 'category.slug'),
  };
}

export function decodeCategoryOption(value: unknown): CategoryOption {
  const x = object(value);
  return {
    ...decodeCategory(x),
    parentId: x.parentId === null ? null : integer(x.parentId, 'parentId', 1),
  };
}

export function decodeProduct(value: unknown): ProductSummary {
  const x = object(value);
  const amount = quantity(x.quantity);
  const amountUnit = unit(x.quantityUnit);
  if ((amount === null) !== (amountUnit === null)) {
    return invalid('quantity and quantityUnit');
  }
  return {
    id: integer(x.id, 'product.id', 1),
    name: text(x.name, 'product.name'),
    brand: x.brand === null ? null : decodeBrand(x.brand),
    category: x.category === null ? null : decodeCategory(x.category),
    quantity: amount,
    quantityUnit: amountUnit,
    packCount: integer(x.packCount, 'packCount', 1),
    variableWeight: bool(x.variableWeight, 'variableWeight'),
    imageUrl: nullableText(x.imageUrl, 'imageUrl'),
  };
}

export function decodeProductDetails(value: unknown): ProductDetails {
  const x = object(value);
  return { ...decodeProduct(x), description: nullableText(x.description, 'description') };
}

export function decodePage<T>(
  value: unknown,
  decodeItem: (value: unknown) => T,
  expectedPage: number,
  expectedSize: number,
): Page<T> {
  const x = object(value);
  const page = integer(x.page, 'page', 0);
  const size = integer(x.size, 'size', 1);
  const totalElements = integer(x.totalElements, 'totalElements', 0);
  const totalPages = integer(x.totalPages, 'totalPages', 0);
  const hasNext = bool(x.hasNext, 'hasNext');
  const hasPrevious = bool(x.hasPrevious, 'hasPrevious');

  if (page !== expectedPage || size !== expectedSize || size > 100) {
    return invalid('requested page or size');
  }
  if (totalPages !== Math.ceil(totalElements / size) ||
      hasNext !== (page + 1 < totalPages) || hasPrevious !== (page > 0)) {
    return invalid('pagination metadata');
  }
  if (!Array.isArray(x.items) || x.items.length > size) {
    return invalid('items');
  }
  // Beyond-end pages are valid, but cannot contain items.
  if (x.items.length !== Math.max(0, Math.min(size, totalElements - page * size))) {
    return invalid('item count');
  }
  return {
    items: x.items.map(decodeItem),
    page, size, totalElements, totalPages, hasNext, hasPrevious,
  };
}

const exclusionReasons: readonly PriceExclusionReason[] = [
  'NO_OBSERVATION', 'IDENTITY_UNCONFIRMED', 'IDENTITY_MISMATCH',
  'VARIABLE_WEIGHT', 'PACKAGE_CONTEXT_UNKNOWN', 'PACKAGE_CONTEXT_MISMATCH',
  'UNSUPPORTED_PRICE_BASIS', 'UNSUPPORTED_CURRENCY', 'MISSING_SELLING_PRICE',
  'INVALID_SELLING_PRICE', 'UNAVAILABLE', 'AVAILABILITY_UNKNOWN',
  'INVALID_TIMESTAMPS', 'STALE', 'LATER_SEEN_WITHOUT_PRICE_VERIFICATION',
  'VERIFICATION_RUN_NOT_SUCCESSFUL', 'PROMOTION_TERMS_UNCONFIRMED',
];

function enumValue<T extends string>(value: unknown, allowed: readonly T[], field: string): T {
  return typeof value === 'string' && (allowed as readonly string[]).includes(value)
    ? value as T : invalid(field);
}

// Stored decimals have NUMERIC(12,4) precision. These bounds ensure distinct
// database values remain distinct JS numbers; monetary display must preserve
// up to four decimal places. An observed invalid signed amount is not ranked.
function decimal(value: unknown, field: string): number | null {
  if (value === null) return null;
  return typeof value === 'number' && Number.isFinite(value) &&
    Math.abs(value) < 100_000_000 && Number(value.toFixed(4)) === value
    ? value : invalid(field);
}

function comparableAmount(value: unknown, field: string): number | null {
  const amount = decimal(value, field);
  return amount !== null && amount < 0 ? invalid(field) : amount;
}

// Java Instant is UTC, with optional sub-second precision up to nanoseconds.
// Validate the calendar date as well as syntax, without using the browser's
// current clock to calculate freshness.
function instant(value: unknown, field: string): string {
  const s = text(value, field);
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?Z$/.test(s)) return invalid(field);
  const millis = Date.parse(s);
  if (!Number.isFinite(millis) || new Date(millis).toISOString().slice(0, 19) !== s.slice(0, 19)) {
    return invalid(field);
  }
  return s;
}

function nullableInstant(value: unknown, field: string): string | null {
  return value === null ? null : instant(value, field);
}

function decodeObservedPrice(value: unknown): ObservedRetailerPrice {
  const x = object(value);
  return {
    quantity: quantity(x.quantity),
    quantityUnit: unit(x.quantityUnit),
    packCount: x.packCount === null ? null : integer(x.packCount, 'observedPrice.packCount', 1),
    priceBasis: enumValue(x.priceBasis, ['PACKAGE', 'KG', 'L', 'PCS', 'UNKNOWN'] as const, 'priceBasis'),
    sellingPrice: decimal(x.sellingPrice, 'sellingPrice'),
    regularPrice: comparableAmount(x.regularPrice, 'regularPrice'),
    loyaltyPrice: comparableAmount(x.loyaltyPrice, 'loyaltyPrice'),
    currency: text(x.currency, 'observedPrice.currency'),
    unitPrice: comparableAmount(x.unitPrice, 'unitPrice'),
    unitPriceUnit: unit(x.unitPriceUnit),
    depositAmount: comparableAmount(x.depositAmount, 'depositAmount'),
    availability: enumValue(x.availability, ['IN_STOCK', 'OUT_OF_STOCK', 'UNAVAILABLE', 'UNKNOWN'] as const, 'availability'),
    promotionDescription: nullableText(x.promotionDescription, 'promotionDescription'),
    promotionStartAt: nullableInstant(x.promotionStartAt, 'promotionStartAt'),
    promotionEndAt: nullableInstant(x.promotionEndAt, 'promotionEndAt'),
    partialCoverage: bool(x.partialCoverage, 'partialCoverage'),
  };
}

function decodeOffer(value: unknown): RetailerPriceOffer {
  const x = object(value);
  const r = object(x.retailer);
  if (!Array.isArray(x.reasons) || x.reasons.length > exclusionReasons.length) {
    return invalid('reasons');
  }
  const reasons = x.reasons.map(reason => enumValue(reason, exclusionReasons, 'reason'));
  if (new Set(reasons).size !== reasons.length) return invalid('duplicate reasons');
  const offer: RetailerPriceOffer = {
    listingId: integer(x.listingId, 'listingId', 1),
    retailer: {
      id: integer(r.id, 'retailer.id', 1),
      code: text(r.code, 'retailer.code'),
      name: text(r.name, 'retailer.name'),
    },
    productUrl: nullableText(x.productUrl, 'productUrl'),
    listingLastSeenAt: nullableInstant(x.listingLastSeenAt, 'listingLastSeenAt'),
    observedAt: nullableInstant(x.observedAt, 'observedAt'),
    lastVerifiedAt: nullableInstant(x.lastVerifiedAt, 'lastVerifiedAt'),
    freshness: enumValue(x.freshness, ['FRESH', 'STALE', 'UNKNOWN'] as const, 'freshness'),
    comparable: bool(x.comparable, 'comparable'),
    comparableSellingPrice: comparableAmount(x.comparableSellingPrice, 'comparableSellingPrice'),
    reasons,
    observedPrice: x.observedPrice === null ? null : decodeObservedPrice(x.observedPrice),
  };
  // Check response consistency, not eligibility rules. Never repair bad data
  // by converting historical prices into comparable amounts.
  if (offer.comparable) {
    if (offer.freshness !== 'FRESH' || reasons.length !== 0 ||
        offer.comparableSellingPrice === null ||
        offer.observedPrice?.sellingPrice !== offer.comparableSellingPrice) {
      return invalid('comparable offer');
    }
  } else if (offer.comparableSellingPrice !== null || reasons.length === 0) {
    return invalid('non-comparable offer');
  }
  const suppressed = reasons.some(reason => reason === 'NO_OBSERVATION' ||
    reason === 'IDENTITY_UNCONFIRMED' || reason === 'IDENTITY_MISMATCH');
  if (suppressed !== (offer.observedPrice === null) ||
      (suppressed && (offer.observedAt !== null || offer.lastVerifiedAt !== null ||
        offer.freshness !== 'UNKNOWN'))) {
    return invalid('suppressed observation');
  }
  return offer;
}

export function decodePriceComparison(value: unknown, expectedProductId: number): ProductPriceComparison {
  const x = object(value);
  const productId = integer(x.productId, 'productId', 1);
  const totalListings = integer(x.totalListings, 'totalListings', 0);
  const comparableOfferCount = integer(x.comparableOfferCount, 'comparableOfferCount', 0);
  const lowestComparableSellingPrice = comparableAmount(x.lowestComparableSellingPrice, 'lowestComparableSellingPrice');
  const maxAgeSeconds = integer(x.maxAgeSeconds, 'maxAgeSeconds', 60);
  if (productId !== expectedProductId || x.currency !== 'EUR' || maxAgeSeconds > 2_592_000 ||
      maxAgeSeconds % 60 !== 0 || !Array.isArray(x.offers) ||
      totalListings > 500 || x.offers.length !== totalListings) {
    return invalid('comparison envelope');
  }
  const offers = x.offers.map(decodeOffer);
  if (new Set(offers.map(offer => offer.listingId)).size !== offers.length) {
    return invalid('duplicate listing');
  }
  const amounts = offers.flatMap(offer => offer.comparableSellingPrice === null
    ? [] : [offer.comparableSellingPrice]);
  // Check that the server summary corresponds to the complete returned set.
  // Keep the backend order and its authoritative comparable flags unchanged.
  if (amounts.length !== comparableOfferCount ||
      lowestComparableSellingPrice !== (amounts.length ? Math.min(...amounts) : null)) {
    return invalid('comparison summary');
  }
  return {
    productId, asOf: instant(x.asOf, 'asOf'), maxAgeSeconds, currency: 'EUR',
    totalListings, comparableOfferCount, lowestComparableSellingPrice, offers,
  };
}
