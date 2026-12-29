/** Public DTOs from the read-only product discovery API (issue #41). */
export type QuantityUnit = 'KG' | 'L' | 'PCS';

export interface BrandSummary {
  id: number;
  name: string;
}

export interface CategorySummary {
  id: number;
  name: string;
  slug: string;
}

export interface CategoryOption extends CategorySummary {
  parentId: number | null;
}

export interface ProductSummary {
  id: number;
  name: string;
  brand: BrandSummary | null;
  category: CategorySummary | null;
  /** Total package quantity, not quantity per pack. */
  quantity: number | null;
  quantityUnit: QuantityUnit | null;
  packCount: number;
  variableWeight: boolean;
  imageUrl: string | null;
}

export interface ProductDetails extends ProductSummary {
  description: string | null;
}

export interface Page<T> {
  items: T[];
  /** Zero-based page index, also for empty or beyond-end pages. */
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}

export interface PageParams {
  page?: number;
  size?: number;
}

export interface ProductSearchParams extends PageParams {
  q?: string;
  brandId?: number;
  categoryId?: number;
}

// Read-only stored price comparison contract (issue #43).
export type PriceFreshness = 'FRESH' | 'STALE' | 'UNKNOWN';
export type PriceBasis = 'PACKAGE' | QuantityUnit | 'UNKNOWN';
export type AvailabilityStatus = 'IN_STOCK' | 'OUT_OF_STOCK' | 'UNAVAILABLE' | 'UNKNOWN';
export type PriceExclusionReason =
  | 'NO_OBSERVATION' | 'IDENTITY_UNCONFIRMED' | 'IDENTITY_MISMATCH'
  | 'VARIABLE_WEIGHT' | 'PACKAGE_CONTEXT_UNKNOWN' | 'PACKAGE_CONTEXT_MISMATCH'
  | 'UNSUPPORTED_PRICE_BASIS' | 'UNSUPPORTED_CURRENCY' | 'MISSING_SELLING_PRICE'
  | 'INVALID_SELLING_PRICE' | 'UNAVAILABLE' | 'AVAILABILITY_UNKNOWN'
  | 'INVALID_TIMESTAMPS' | 'STALE' | 'LATER_SEEN_WITHOUT_PRICE_VERIFICATION'
  | 'VERIFICATION_RUN_NOT_SUCCESSFUL' | 'PROMOTION_TERMS_UNCONFIRMED';

export interface RetailerSummary {
  id: number;
  code: string;
  name: string;
}

/** Stored observation context, not a live quote. Null means unknown. */
export interface ObservedRetailerPrice {
  quantity: number | null;
  quantityUnit: QuantityUnit | null;
  packCount: number | null;
  priceBasis: PriceBasis;
  sellingPrice: number | null;
  regularPrice: number | null;
  loyaltyPrice: number | null;
  currency: string;
  unitPrice: number | null;
  unitPriceUnit: QuantityUnit | null;
  depositAmount: number | null;
  availability: AvailabilityStatus;
  promotionDescription: string | null;
  promotionStartAt: string | null;
  promotionEndAt: string | null;
  partialCoverage: boolean;
}

export interface RetailerPriceOffer {
  listingId: number;
  retailer: RetailerSummary;
  productUrl: string | null;
  listingLastSeenAt: string | null;
  observedAt: string | null;
  lastVerifiedAt: string | null;
  freshness: PriceFreshness;
  comparable: boolean;
  comparableSellingPrice: number | null;
  reasons: PriceExclusionReason[];
  observedPrice: ObservedRetailerPrice | null;
}

/** Complete set of active matched listings, not all retailers in the market. */
export interface ProductPriceComparison {
  productId: number;
  asOf: string;
  maxAgeSeconds: number;
  currency: 'EUR';
  totalListings: number;
  comparableOfferCount: number;
  lowestComparableSellingPrice: number | null;
  offers: RetailerPriceOffer[];
}
