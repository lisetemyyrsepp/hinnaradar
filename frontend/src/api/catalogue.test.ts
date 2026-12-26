import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { getProductDetails, listBrands, listCategories, searchProducts } from './catalogue';
import { ApiError, isAbortError } from './errors';
import type { Page, ProductSummary } from './types';

const sample: ProductSummary = {
  id: 1,
  name: 'Näidis kõrvitsaseemned',
  brand: { id: 2, name: 'Näidisbränd' },
  category: { id: 3, name: 'Seemned', slug: 'seemned' },
  quantity: 0.4,
  quantityUnit: 'KG',
  packCount: 2,
  variableWeight: false,
  imageUrl: null,
};

function pageOf<T>(items: T[], page = 0, size = 20, totalElements = items.length): Page<T> {
  const totalPages = Math.ceil(totalElements / size);
  return { items, page, size, totalElements, totalPages, hasNext: page + 1 < totalPages, hasPrevious: page > 0 };
}

const fetchMock = vi.fn<typeof fetch>();
function reply(value: unknown, status = 200) {
  fetchMock.mockResolvedValueOnce(new Response(JSON.stringify(value), {
    status,
    headers: { 'Content-Type': 'application/json' },
  }));
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(() => { vi.unstubAllGlobals(); });

describe('catalogue API requests', () => {
  it('uses the relative same-origin search endpoint with explicit defaults', async () => {
    reply(pageOf([sample]));
    expect(await searchProducts()).toEqual(pageOf([sample]));
    expect(fetchMock).toHaveBeenCalledWith('/api/products?page=0&size=20',
      expect.objectContaining({ method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin' }));
  });

  it('encodes literal Estonian characters, wildcard characters and delimiters exactly once', async () => {
    reply(pageOf([], 1, 25, 0));
    const q = '  õun & 100%_! + #  ';
    await searchProducts({ q, brandId: 7, categoryId: 9, page: 1, size: 25 });
    const path = String(fetchMock.mock.calls[0][0]);
    const url = new URL(path, 'http://localhost');
    expect(url.pathname).toBe('/api/products');
    expect(Object.fromEntries(url.searchParams)).toEqual({
      page: '1', size: '25', q, brandId: '7', categoryId: '9',
    });
  });

  it('omits empty and absent search filters', async () => {
    reply(pageOf([]));
    await searchProducts({ q: '' });
    expect(fetchMock.mock.calls[0][0]).toBe('/api/products?page=0&size=20');
  });

  it('returns an empty beyond-end page without turning it into an error', async () => {
    const empty = pageOf([], 5, 20, 1);
    reply(empty);
    expect(await searchProducts({ page: 5 })).toEqual(empty);
  });

  it('passes the supplied AbortSignal to fetch', async () => {
    const controller = new AbortController();
    reply(pageOf([]));
    await searchProducts({}, controller.signal);
    expect(fetchMock.mock.calls[0][1]?.signal).toBe(controller.signal);
  });

  it('reads one brand metadata page without product search parameters', async () => {
    const brands = pageOf([{ id: 2, name: 'Näidisbränd' }], 1, 1, 2);
    reply(brands);
    expect(await listBrands({ page: 1, size: 1 })).toEqual(brands);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/brands?page=1&size=1');
  });

  it('preserves nullable category parents and the metadata envelope', async () => {
    const categories = pageOf([
      { id: 3, name: 'Toit', slug: 'toit', parentId: null },
      { id: 4, name: 'Seemned', slug: 'seemned', parentId: 3 },
    ]);
    reply(categories);
    expect(await listCategories()).toEqual(categories);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/categories?page=0&size=20');
  });

  it('reads details using a canonical product ID and preserves nullable descriptions', async () => {
    reply({ ...sample, description: null });
    expect(await getProductDetails(1)).toEqual({ ...sample, description: null });
    expect(fetchMock.mock.calls[0][0]).toBe('/api/products/1');
  });
});

describe('request validation', () => {
  it.each([{ page: -1 }, { page: 1.5 }, { size: 0 }, { size: 101 }, { size: 1.1 },
    { page: 1001, size: 100 }, { brandId: 0 }, { categoryId: -1 },
    { brandId: Number.MAX_SAFE_INTEGER + 1 }, { categoryId: Infinity }])
    ('rejects invalid pagination or IDs before fetch: %j', async (params) => {
      await expect(searchProducts(params)).rejects.toMatchObject({ kind: 'validation' });
      expect(fetchMock).not.toHaveBeenCalled();
    });

  it.each(['a'.repeat(201), 'x\u0000y', 'x\u200By', '\uD800'])
    ('rejects unsupported query text before fetch', async (q) => {
      await expect(searchProducts({ q })).rejects.toMatchObject({ kind: 'validation' });
      expect(fetchMock).not.toHaveBeenCalled();
    });

  it('allows the exact Unicode code-point and offset boundaries', async () => {
    reply(pageOf([], 1000, 100, 0));
    await searchProducts({ q: '🍎'.repeat(200), page: 1000, size: 100 });
    expect(fetchMock).toHaveBeenCalledOnce();
  });

  it('applies the same validation to metadata and details', async () => {
    await expect(listBrands({ size: 101 })).rejects.toBeInstanceOf(ApiError);
    await expect(listCategories({ page: -1 })).rejects.toMatchObject({ kind: 'validation' });
    await expect(getProductDetails(0)).rejects.toMatchObject({ kind: 'validation' });
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

describe('response validation', () => {
  it('preserves total package quantity without multiplying by pack count', async () => {
    reply(pageOf([sample]));
    expect((await searchProducts()).items[0]).toMatchObject({ quantity: 0.4, packCount: 2 });
  });

  it('accepts products with legitimately unknown metadata', async () => {
    const unknown = { ...sample, brand: null, category: null, quantity: null, quantityUnit: null, imageUrl: null };
    reply(pageOf([unknown]));
    expect((await searchProducts()).items[0]).toEqual(unknown);
  });

  it.each([
    { ...sample, id: '1' },
    { ...sample, id: Number.MAX_SAFE_INTEGER + 1 },
    { ...sample, brand: { id: 2 } },
    { ...sample, category: undefined },
    { ...sample, quantity: -1 },
    { ...sample, quantity: '0.4' },
    { ...sample, quantityUnit: 'G' },
    { ...sample, quantityUnit: null },
    { ...sample, packCount: 0 },
    { ...sample, variableWeight: 'false' },
    { ...sample, imageUrl: 12 },
  ])('rejects invalid product fields', async (item) => {
    reply(pageOf([item]));
    await expect(searchProducts()).rejects.toMatchObject({ kind: 'invalid-response' });
  });

  it.each([
    null,
    [],
    { ...pageOf([]), items: {} },
    { ...pageOf([]), page: 1 },
    { ...pageOf([]), size: 100 },
    { ...pageOf([]), totalElements: -1 },
    { ...pageOf([]), totalPages: 1 },
    { ...pageOf([]), hasNext: true },
    { ...pageOf([]), hasPrevious: true },
    { ...pageOf([]), totalElements: 2, totalPages: 1 },
  ].map(body => ({ body })))('rejects a malformed or inconsistent pagination envelope', async ({ body }) => {
    reply(body);
    await expect(searchProducts()).rejects.toMatchObject({ kind: 'invalid-response' });
  });

  it('rejects malformed metadata items and unexpected detail IDs', async () => {
    reply(pageOf([{ id: 2, name: 7 }]));
    await expect(listBrands()).rejects.toMatchObject({ kind: 'invalid-response' });
    reply(pageOf([{ id: 3, name: 'Toit', slug: 'toit' }]));
    await expect(listCategories()).rejects.toMatchObject({ kind: 'invalid-response' });
    reply({ ...sample, id: 2, description: null });
    await expect(getProductDetails(1)).rejects.toMatchObject({ kind: 'invalid-response' });
  });

  it('does not expose unexpected internal fields on a decoded product', async () => {
    reply(pageOf([{ ...sample, normalizedName: 'internal', price: 99 }]));
    expect((await searchProducts()).items[0]).toEqual(sample);
  });
});

describe('request failures', () => {
  it('classifies a deliberate backend validation error without exposing its message', async () => {
    reply({ code: 'INVALID_REQUEST', message: 'do not display this raw message' }, 400);
    await expect(searchProducts()).rejects.toMatchObject({
      kind: 'http', status: 400, code: 'INVALID_REQUEST', message: 'Catalogue HTTP error',
    });
  });

  it('preserves the not-found status and known error code', async () => {
    reply({ code: 'PRODUCT_NOT_FOUND', message: 'Product not found' }, 404);
    await expect(getProductDetails(1)).rejects.toMatchObject({
      kind: 'http', status: 404, code: 'PRODUCT_NOT_FOUND',
    });
  });

  it('handles a non-JSON upstream failure without exposing raw HTML', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>internal error</html>', { status: 502 }));
    await expect(searchProducts()).rejects.toMatchObject({ kind: 'http', status: 502, code: undefined });
  });

  it('does not trust arbitrary server error codes', async () => {
    reply({ code: 'INTERNAL_DIAGNOSTIC', message: 'secret' }, 500);
    await expect(searchProducts()).rejects.toMatchObject({ kind: 'http', status: 500, code: undefined });
  });

  it('classifies network failures without exposing low-level diagnostics', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('connection refused'));
    await expect(searchProducts()).rejects.toMatchObject({
      kind: 'network', message: 'Catalogue request failed',
    });
  });

  it('classifies a non-JSON successful response as invalid', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>not JSON</html>'));
    await expect(searchProducts()).rejects.toMatchObject({ kind: 'invalid-response' });
  });

  it('propagates cancellation instead of disguising it as a network error', async () => {
    const aborted = new DOMException('Aborted', 'AbortError');
    fetchMock.mockRejectedValueOnce(aborted);
    await expect(searchProducts()).rejects.toBe(aborted);
    expect(isAbortError(aborted)).toBe(true);
    expect(isAbortError(new Error('Other'))).toBe(false);
  });

  it('also propagates a cancellation while reading the response body', async () => {
    const aborted = new DOMException('Aborted', 'AbortError');
    const response = new Response(null);
    vi.spyOn(response, 'json').mockRejectedValueOnce(aborted);
    fetchMock.mockResolvedValueOnce(response);
    await expect(searchProducts()).rejects.toBe(aborted);
  });
});
