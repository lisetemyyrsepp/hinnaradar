import { expect, test } from '@playwright/test';
import type { APIResponse, Response as BrowserResponse } from '@playwright/test';
import { localBackendOrigin } from '../localBackendOrigin';
import { decodePriceComparison, decodeProduct, decodeProductDetails } from '../src/api/decoders';
import { formatMoney } from '../src/details/pricePresentation';

const uiOrigin = 'http://127.0.0.1:4173';
const backendOrigin = localBackendOrigin(process.env.HINNARADAR_BACKEND_PORT);

interface PageEnvelope {
  items: unknown[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}

async function assertEnvelope(response: APIResponse | BrowserResponse, size: number): Promise<PageEnvelope> {
  expect(response.status(), 'Expected a successful local catalogue read: ' + response.url()).toBe(200);
  expect(response.headers()['content-type']).toContain('application/json');
  const result = await response.json() as PageEnvelope;
  expect(Array.isArray(result.items)).toBe(true);
  expect(result.page).toBe(0);
  expect(result.size).toBe(size);
  expect(Number.isSafeInteger(result.totalElements)).toBe(true);
  expect(result.totalElements).toBeGreaterThanOrEqual(0);
  expect(result.totalPages).toBe(Math.ceil(result.totalElements / size));
  expect(result.hasNext).toBe(result.totalPages > 1);
  expect(result.hasPrevious).toBe(false);
  return result;
}

test('local discovery endpoints respond directly and through the Vite preview proxy', async ({ request }) => {
  const paths = [
    '/api/products?page=0&size=20',
    '/api/brands?page=0&size=100',
    '/api/categories?page=0&size=100',
    '/api/products?q=piim&page=0&size=20',
  ];
  for (const path of paths) {
    const size = Number(new URL(path, backendOrigin).searchParams.get('size'));
    await assertEnvelope(await request.get(backendOrigin + path), size);
    await assertEnvelope(await request.get(uiOrigin + path), size);
  }
});

test('the built browser UI renders actual local catalogue responses and submits a real search', async ({ page }) => {
  // Avoid all external image / retailer traffic even if the development DB
  // contains image URLs. Do not intercept or fabricate any local API response.
  await page.route('**/*', route =>
    new URL(route.request().url()).origin === uiOrigin ? route.continue() : route.abort());

  const responseFor = (path: string, q?: string) => page.waitForResponse(response => {
    const url = new URL(response.url());
    return url.origin === uiOrigin && url.pathname === path &&
      (q === undefined || url.searchParams.get('q') === q);
  });

  const products = responseFor('/api/products');
  const brands = responseFor('/api/brands');
  const categories = responseFor('/api/categories');
  await page.goto('/');
  const initial = await assertEnvelope(await products, 20);
  await assertEnvelope(await brands, 100);
  await assertEnvelope(await categories, 100);

  const heading = page.getByRole('heading', { name: /Leitud tooteid:/ });
  const count = new Intl.NumberFormat('et-EE');
  await expect(page.getByRole('heading', { name: 'Toodete otsing' })).toBeVisible();
  await expect(heading).toHaveText('Leitud tooteid: ' + count.format(initial.totalElements));
  if (initial.items.length > 0) {
    await expect(page.getByRole('list', { name: 'Tooted' }).getByRole('article')).toHaveCount(initial.items.length);
  } else {
    await expect(page.getByText('Tooteid ei leitud.')).toBeVisible();
  }
  await expect(page.getByRole('searchbox', { name: 'Toote nimi' })).toBeVisible();
  await expect(page.getByRole('combobox', { name: 'Bränd' })).toBeVisible();
  await expect(page.getByRole('combobox', { name: 'Kategooria' })).toBeVisible();
  await expect(page.getByText('Valikute laadimine ebaõnnestus.')).toHaveCount(0);
  const search = responseFor('/api/products', 'piim');
  await page.getByRole('searchbox').fill('piim');
  await page.getByRole('button', { name: /^Otsi$/ }).click();
  const filtered = await assertEnvelope(await search, 20);
  await expect(heading).toHaveText('Leitud tooteid: ' + count.format(filtered.totalElements));
  await expect(page.getByText('Toodete laadimine ebaõnnestus.')).toHaveCount(0);
  console.log('Local catalogue smoke: initial=' + initial.totalElements + ', search=' + filtered.totalElements);
});

async function assertError(response: APIResponse | BrowserResponse, status: number, code: string) {
  expect(response.status(), 'Expected deliberate local API error: ' + response.url()).toBe(status);
  expect(response.headers()['content-type']).toContain('application/json');
  expect(await response.json()).toMatchObject({ code });
}

test('actual detail and comparison API errors are safe through the backend and preview proxy', async ({ request, page }) => {
  // Choose a confirmed absent ID in the frontend's safe integer range; never
  // create or delete a product to get this state.
  let absentId: number | null = null;
  for (let offset = 0; offset < 10; offset++) {
    const candidate = Number.MAX_SAFE_INTEGER - offset;
    const response = await request.get(backendOrigin + '/api/products/' + candidate);
    if (response.status() === 404) {
      await assertError(response, 404, 'PRODUCT_NOT_FOUND');
      absentId = candidate;
      break;
    }
    expect(response.status()).toBe(200);
  }
  expect(absentId, 'Could not identify an absent product ID safely').not.toBeNull();
  const id = absentId!;
  for (const base of [backendOrigin, uiOrigin]) {
    await assertError(await request.get(base + '/api/products/0'), 400, 'INVALID_REQUEST');
    await assertError(await request.get(base + '/api/products/0/prices'), 400, 'INVALID_REQUEST');
    await assertError(await request.get(base + '/api/products/' + id), 404, 'PRODUCT_NOT_FOUND');
    await assertError(await request.get(base + '/api/products/' + id + '/prices'), 404, 'PRODUCT_NOT_FOUND');
    await assertError(await request.get(base + '/api/products/' + id + '/prices?size=1'), 400, 'INVALID_REQUEST');
  }

  const paths: string[] = [];
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if (url.origin !== uiOrigin) return route.abort();
    if (url.pathname.startsWith('/api/')) paths.push(url.pathname);
    return route.continue();
  });
  const result = page.waitForResponse(response => {
    const url = new URL(response.url());
    return url.origin === uiOrigin && url.pathname === '/api/products/' + id;
  });
  await page.goto('/products/' + id);
  await assertError(await result, 404, 'PRODUCT_NOT_FOUND');
  await expect(page.getByRole('heading', { name: 'Toodet ei leitud' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Hinnavõrdlus' })).toHaveCount(0);
  expect(paths).toEqual(['/api/products/' + id]);
  console.log('Local detail error smoke: real 400/404 responses and missing-product browser state validated.');
});

test('actual active product details and complete price comparison render without API mocks', async ({ request, page }) => {
  const catalogue = await assertEnvelope(await request.get(backendOrigin + '/api/products?page=0&size=20'), 20);
  if (catalogue.items.length === 0) {
    console.log('LOCAL_PRODUCT_DETAILS_SUCCESS_PATH=SKIPPED_EMPTY_CATALOGUE');
    test.skip(true, 'No active canonical products in the local database; populated success path not exercised.');
    return;
  }

  // Read a canonical ID returned by the real discovery endpoint.
  const selected = decodeProduct(catalogue.items[0]);
  const id = selected.id;
  const detailPath = '/api/products/' + id;
  const pricePath = detailPath + '/prices';

  for (const base of [backendOrigin, uiOrigin]) {
    const detail = await request.get(base + detailPath);
    expect(detail.status()).toBe(200);
    expect(detail.headers()['content-type']).toContain('application/json');
    const decoded = decodeProductDetails(await detail.json());
    expect(decoded.id).toBe(id);
    const price = await request.get(base + pricePath);
    if (price.status() === 409) {
      await assertError(price, 409, 'COMPARISON_TOO_LARGE');
      console.log('LOCAL_PRODUCT_DETAILS_SUCCESS_PATH=SKIPPED_OVERSIZED_COMPARISON');
      test.skip(true, 'First active product exceeds the comparison limit; no complete success payload available.');
      return;
    }
    expect(price.status()).toBe(200);
    expect(price.headers()['content-type']).toContain('application/json');
    expect(price.headers()['cache-control']).toContain('no-store');
    decodePriceComparison(await price.json(), id);
  }

  const paths: string[] = [];
  // No local API mocking: only prevent external image/retailer traffic.
  await page.route('**/*', route => {
    const url = new URL(route.request().url());
    if (url.origin !== uiOrigin) return route.abort();
    if (url.pathname.startsWith('/api/')) paths.push(url.pathname);
    return route.continue();
  });
  const responseFor = (path: string) => page.waitForResponse(response => {
    const url = new URL(response.url());
    return url.origin === uiOrigin && url.pathname === path && !url.search;
  });
  const detailResponse = responseFor(detailPath);
  const priceResponse = responseFor(pricePath);
  await page.goto('/products/' + id);
  const detail = await detailResponse;
  expect(detail.status()).toBe(200);
  const product = decodeProductDetails(await detail.json());
  expect(product.id).toBe(id);
  const price = await priceResponse;
  expect(price.status()).toBe(200);
  const comparison = decodePriceComparison(await price.json(), id);
  const region = page.getByRole('region', { name: 'Hinnavõrdlus' });

  await expect(page.getByRole('heading', { name: product.name, exact: true, level: 1 })).toBeVisible();
  await expect(region.locator('.comparison-minimum')).toHaveText(
    formatMoney(comparison.lowestComparableSellingPrice, comparison.currency) ?? 'Võrreldavat hinda ei leitud',
  );
  await expect(region.locator('.comparison-count')).toHaveText(
    comparison.comparableOfferCount + ' / ' + comparison.totalListings + ' pakkumist võrreldavad',
  );
  const actualOffers = region.getByRole('article');
  await expect(actualOffers).toHaveCount(comparison.totalListings);
  const expectedLowest = comparison.offers.filter(offer => offer.comparable &&
    offer.comparableSellingPrice !== null &&
    offer.comparableSellingPrice === comparison.lowestComparableSellingPrice).length;
  await expect(region.locator('.retailer-offer-lowest')).toHaveCount(expectedLowest);
  if (comparison.totalListings === 0) {
    await expect(region.getByText('Sobitatud poepakkumisi ei leitud.')).toBeVisible();
  }
  await expect(region.locator('.offer-content h3')).toHaveText(comparison.offers.map(offer => offer.retailer.name));
  expect(paths).toEqual([detailPath, pricePath]);
  console.log('LOCAL_PRODUCT_DETAILS_SUCCESS_PATH=PASSED; listings=' + comparison.totalListings +
    '; comparable=' + comparison.comparableOfferCount + '; lowest=' + expectedLowest);
});
