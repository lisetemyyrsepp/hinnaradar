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
