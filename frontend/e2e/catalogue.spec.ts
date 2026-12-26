import { expect, test } from '@playwright/test';
import type { Page as BrowserPage } from '@playwright/test';
import type { BrandSummary, CategoryOption, Page, ProductSummary } from '../src/api/types';

const origin = 'http://127.0.0.1:4173';
const image = 'https://images.example.test/product.png';
const brokenImage = 'https://images.example.test/missing.png';
const brands: BrandSummary[] = [
  { id: 2, name: 'Näidisbränd' }, { id: 4, name: 'Teine näidisbränd' },
];
const categories: CategoryOption[] = [
  { id: 3, name: 'Piimatooted', slug: 'piimatooted', parentId: null },
  { id: 5, name: 'Joogid', slug: 'joogid', parentId: null },
];

function sample(id: number, overrides: Partial<ProductSummary> = {}): ProductSummary {
  return {
    id,
    name: 'Näidistoode ' + id,
    brand: brands[0],
    category: { id: 3, name: 'Piimatooted', slug: 'piimatooted' },
    quantity: 0.4,
    quantityUnit: 'KG',
    packCount: 2,
    variableWeight: false,
    imageUrl: null,
    ...overrides,
  };
}

const examples: ProductSummary[] = [
  sample(1, { name: 'Näidis piim', quantity: 1.5, quantityUnit: 'L', packCount: 1, imageUrl: image }),
  sample(2, { name: 'Näidis seemned', imageUrl: brokenImage }),
  sample(3, { name: 'Näidis õun', brand: null, category: null, quantity: null, quantityUnit: null, packCount: 1, variableWeight: true }),
  ...Array.from({ length: 18 }, (_, i) => sample(i + 4)),
];

function pageOf<T>(items: T[], url: URL): Page<T> {
  const page = Number(url.searchParams.get('page'));
  const size = Number(url.searchParams.get('size'));
  const totalElements = items.length;
  const totalPages = Math.ceil(totalElements / size);
  return {
    items: items.slice(page * size, (page + 1) * size),
    page, size, totalElements, totalPages,
    hasNext: page + 1 < totalPages, hasPrevious: page > 0,
  };
}

interface MockOptions {
  products?: ProductSummary[];
  failFirstProductRequest?: boolean;
  failFirstBrandRequest?: boolean;
}

/** All API responses are synthetic and all nonlocal traffic is intercepted. */
async function mockCatalogue(page: BrowserPage, options: MockOptions = {}) {
  const requested: URL[] = [];
  let failedProducts = false;
  let failedBrands = false;
  const products = options.products ?? examples;
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.href === image) {
      // Tiny synthetic PNG, not a retailer image or a network request.
      return route.fulfill({
        contentType: 'image/png',
        body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGNMmFvBwMDAxMDAwMDAAAARjgF5U2CJCQAAAABJRU5ErkJggg==', 'base64'),
      });
    }
    if (url.href === brokenImage) return route.fulfill({ status: 404, body: '' });
    if (url.origin !== origin) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();

    requested.push(url);
    if (url.pathname === '/api/products') {
      if (options.failFirstProductRequest && !failedProducts) {
        failedProducts = true;
        return route.fulfill({ status: 503, json: { message: 'synthetic diagnostic' } });
      }
      const q = (url.searchParams.get('q') ?? '').trim().toLocaleLowerCase('et-EE');
      const brandId = url.searchParams.get('brandId');
      const categoryId = url.searchParams.get('categoryId');
      const filtered = products.filter(product =>
        product.name.toLocaleLowerCase('et-EE').includes(q) &&
        (brandId === null || product.brand?.id === Number(brandId)) &&
        (categoryId === null || product.category?.id === Number(categoryId)));
      return route.fulfill({ json: pageOf(filtered, url) });
    }
    if (url.pathname === '/api/brands') {
      if (options.failFirstBrandRequest && !failedBrands) {
        failedBrands = true;
        return route.fulfill({ status: 503, json: { message: 'synthetic diagnostic' } });
      }
      return route.fulfill({ json: pageOf(brands, url) });
    }
    if (url.pathname === '/api/categories') return route.fulfill({ json: pageOf(categories, url) });
    return route.fulfill({ status: 404, json: { code: 'NOT_FOUND' } });
  });
  return requested;
}

function productRequests(urls: URL[]) {
  return urls.filter(url => url.pathname === '/api/products');
}

test('built desktop page presents rendered cards and handles successful and broken images', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 980 });
  await mockCatalogue(page);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
  const first = page.getByRole('article', { name: /^Näidis piim$/ });
  await expect(first).toContainText('Kogus: 1,5 l');
  const img = first.locator('img');
  await expect(img).toHaveAttribute('src', image);
  await expect.poll(() => img.evaluate(element => element instanceof HTMLImageElement && element.complete && element.naturalWidth > 0)).toBe(true);
  const second = page.getByRole('article', { name: /^Näidis seemned$/ });
  await second.scrollIntoViewIfNeeded();
  await expect(second.getByText('Pilt puudub')).toBeVisible();
  await expect(second).toContainText('Kogus: 400 g');
  await expect(second).toContainText('Pakke: 2');
  const third = page.getByRole('article', { name: /^Näidis õun$/ });
  await expect(third).toContainText('Kogus teadmata');
  await expect(third).toContainText('Muutuv kaal');
  await expect(page.getByRole('list', { name: 'Tooted' }).getByRole('listitem')).toHaveCount(20);
  expect(await page.locator('.product-list').evaluate(element =>
    getComputedStyle(element).gridTemplateColumns.split(' ').length)).toBeGreaterThanOrEqual(3);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
});

test('mobile layout keeps the filters usable and cards within the viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await mockCatalogue(page);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
  await expect(page.getByRole('searchbox', { name: 'Toote nimi' })).toBeVisible();
  const list = page.getByRole('list', { name: 'Tooted' });
  await expect(list.getByRole('listitem')).toHaveCount(20);
  expect(await list.evaluate(element => getComputedStyle(element).gridTemplateColumns.split(' ').length)).toBe(2);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  await page.getByRole('searchbox').fill('õun');
  await page.getByRole('button', { name: /^Otsi$/ }).click();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 1' })).toBeVisible();
  await expect(list.getByRole('article', { name: /^Näidis õun$/ })).toBeVisible();
  await page.setViewportSize({ width: 320, height: 700 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
});

test('search combines text and filters, then reset returns to the initial page', async ({ page }) => {
  const requests = await mockCatalogue(page);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
  await page.getByRole('combobox', { name: 'Bränd' }).selectOption('2');
  await page.getByRole('combobox', { name: 'Kategooria' }).selectOption('3');
  await page.getByRole('searchbox').fill('piim');
  // No extra product request before explicit submission.
  expect(productRequests(requests)).toHaveLength(1);
  await page.getByRole('searchbox').press('Enter');
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 1' })).toBeVisible();
  expect(Object.fromEntries(productRequests(requests).at(-1)!.searchParams)).toEqual({
    page: '0', size: '20', q: 'piim', brandId: '2', categoryId: '3',
  });
  await expect(page.getByRole('article', { name: /^Näidis piim$/ })).toBeVisible();
  await page.getByRole('button', { name: 'Tühjenda filtrid' }).click();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
  await expect(page.getByRole('searchbox')).toHaveValue('');
  await expect(page.getByRole('combobox', { name: 'Bränd' })).toHaveValue('');
  await expect(page.getByRole('combobox', { name: 'Kategooria' })).toHaveValue('');
  expect(Object.fromEntries(productRequests(requests).at(-1)!.searchParams)).toEqual({ page: '0', size: '20' });
});

test('pagination changes the API page and preserves keyboard focus', async ({ page }) => {
  const requests = await mockCatalogue(page);
  await page.goto('/');
  await expect(page.getByText('Leht 1 / 2')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Eelmine' })).toBeDisabled();
  await page.getByRole('button', { name: 'Järgmine' }).click();
  await expect(page.getByText('Leht 2 / 2')).toBeVisible();
  await expect(page.getByRole('article', { name: /^Näidistoode 21$/ })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Otsingutulemused' })).toBeFocused();
  await expect(page.getByRole('button', { name: 'Järgmine' })).toBeDisabled();
  expect(productRequests(requests).at(-1)!.searchParams.get('page')).toBe('1');
  await page.getByRole('button', { name: 'Eelmine' }).click();
  await expect(page.getByText('Leht 1 / 2')).toBeVisible();
  expect(productRequests(requests).at(-1)!.searchParams.get('page')).toBe('0');
});

test('empty catalogue and no-match search show an honest empty state', async ({ page }) => {
  await mockCatalogue(page, { products: [] });
  await page.goto('/');
  await expect(page.getByText('Tooteid ei leitud.')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 0' })).toBeVisible();
  await expect(page.getByRole('list', { name: 'Tooted' })).toHaveCount(0);
  await page.getByRole('searchbox').fill('puuduv toode');
  await page.getByRole('button', { name: /^Otsi$/ }).click();
  await expect(page.getByText('Tooteid ei leitud.')).toBeVisible();
});

test('independent product and metadata failures offer safe retries', async ({ page }) => {
  const requests = await mockCatalogue(page, { failFirstProductRequest: true, failFirstBrandRequest: true });
  await page.goto('/');
  await expect(page.getByText('Toodete laadimine ebaõnnestus.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Proovi brände uuesti' })).toBeVisible();
  await expect(page.getByText('synthetic diagnostic')).toHaveCount(0);
  await expect(page.getByRole('combobox', { name: 'Kategooria' })).toBeEnabled();
  await page.getByRole('button', { name: /^Proovi uuesti$/ }).click();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
  await page.getByRole('button', { name: 'Proovi brände uuesti' }).click();
  await expect(page.getByRole('combobox', { name: 'Bränd' })).toBeEnabled();
  expect(productRequests(requests)).toHaveLength(2);
  expect(requests.filter(url => url.pathname === '/api/brands')).toHaveLength(2);
});

test('not-found route has accessible navigation back to the real catalogue', async ({ page }) => {
  const requested = await mockCatalogue(page);
  await page.goto('/not-a-page');
  await expect(page.getByRole('heading', { name: 'Lehte ei leitud' })).toBeVisible();
  expect(requested).toHaveLength(0);
  await page.getByRole('link', { name: 'Tagasi toodete juurde' }).click();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 21' })).toBeVisible();
});
