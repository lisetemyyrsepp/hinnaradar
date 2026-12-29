import { ApiError, isAbortError } from './errors';
import {
  decodeBrand, decodeCategoryOption, decodePage, decodeProduct, decodeProductDetails,
  decodePriceComparison,
} from './decoders';
import type {
  BrandSummary, CategoryOption, Page, PageParams, ProductDetails,
  ProductSearchParams, ProductSummary, ProductPriceComparison,
} from './types';

export const DEFAULT_PAGE_SIZE = 20;
export const MAX_PAGE_SIZE = 100;
export const MAX_PAGE_OFFSET = 100_000;
export const MAX_QUERY_LENGTH = 200;

function validation(message: string): never {
  throw new ApiError('validation', message);
}

function requireId(id: number, field: string): number {
  if (!Number.isSafeInteger(id) || id < 1) {
    return validation(field + ' must be a positive safe integer');
  }
  return id;
}

function paging(params: PageParams) {
  const page = params.page ?? 0;
  const size = params.size ?? DEFAULT_PAGE_SIZE;
  if (!Number.isSafeInteger(page) || page < 0) {
    return validation('page must be a non-negative integer');
  }
  if (!Number.isSafeInteger(size) || size < 1 || size > MAX_PAGE_SIZE) {
    return validation('size must be between 1 and 100');
  }
  if (page > Math.floor(MAX_PAGE_OFFSET / size)) {
    return validation('Pagination offset must not exceed 100000');
  }
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  return { page, size, query };
}

function searchText(q: string): string {
  if ([...q].length > MAX_QUERY_LENGTH) {
    return validation('Search text must not exceed 200 characters');
  }
  if (/[\p{Cc}\p{Cf}\p{Cs}]/u.test(q)) {
    return validation('Search text contains unsupported characters');
  }
  // Preserve the literal search text. The backend owns whitespace and LIKE handling.
  return q;
}

async function getJson(path: string, signal?: AbortSignal): Promise<unknown> {
  let response: Response;
  try {
    response = await fetch(path, {
      method: 'GET',
      headers: { Accept: 'application/json' },
      credentials: 'same-origin',
      signal,
    });
  } catch (error) {
    if (signal?.aborted || isAbortError(error)) throw error;
    throw new ApiError('network', 'Catalogue request failed');
  }

  if (!response.ok) {
    let code: string | undefined;
    // Only the documented catalogue error codes are exposed to callers.
    // Do not surface backend messages, stack traces or arbitrary HTML.
    try {
      const body: unknown = await response.json();
      if (typeof body === 'object' && body !== null && 'code' in body &&
          (body.code === 'INVALID_REQUEST' || body.code === 'PRODUCT_NOT_FOUND' ||
           body.code === 'COMPARISON_TOO_LARGE')) {
        code = body.code;
      }
    } catch (error) {
      if (signal?.aborted || isAbortError(error)) throw error;
    }
    throw new ApiError('http', 'Catalogue HTTP error', response.status, code);
  }

  try {
    return await response.json();
  } catch (error) {
    if (signal?.aborted || isAbortError(error)) throw error;
    throw new ApiError('invalid-response', 'Catalogue response is not valid JSON');
  }
}

export async function searchProducts(
  params: ProductSearchParams = {},
  signal?: AbortSignal,
): Promise<Page<ProductSummary>> {
  const { page, size, query } = paging(params);
  if (params.q !== undefined && params.q !== '') query.set('q', searchText(params.q));
  if (params.brandId !== undefined) query.set('brandId', String(requireId(params.brandId, 'brandId')));
  if (params.categoryId !== undefined) query.set('categoryId', String(requireId(params.categoryId, 'categoryId')));
  const json = await getJson('/api/products?' + query.toString(), signal);
  return decodePage(json, decodeProduct, page, size);
}

export async function listBrands(
  params: PageParams = {},
  signal?: AbortSignal,
): Promise<Page<BrandSummary>> {
  const { page, size, query } = paging(params);
  const json = await getJson('/api/brands?' + query.toString(), signal);
  return decodePage(json, decodeBrand, page, size);
}

export async function listCategories(
  params: PageParams = {},
  signal?: AbortSignal,
): Promise<Page<CategoryOption>> {
  const { page, size, query } = paging(params);
  const json = await getJson('/api/categories?' + query.toString(), signal);
  return decodePage(json, decodeCategoryOption, page, size);
}

export async function getProductDetails(id: number, signal?: AbortSignal): Promise<ProductDetails> {
  const product = decodeProductDetails(await getJson('/api/products/' + requireId(id, 'id'), signal));
  if (product.id !== id) {
    throw new ApiError('invalid-response', 'Catalogue response returned an unexpected product');
  }
  return product;
}

/** Fetch the complete bounded comparison; no query parameters or local ranking policy. */
export async function getProductPriceComparison(
  id: number,
  signal?: AbortSignal,
): Promise<ProductPriceComparison> {
  const json = await getJson('/api/products/' + requireId(id, 'id') + '/prices', signal);
  return decodePriceComparison(json, id);
}
