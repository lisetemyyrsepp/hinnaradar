import { expect, test } from '@playwright/test';
import type { Page as BrowserPage } from '@playwright/test';
import type { ProductDetails, ProductPriceComparison, RetailerPriceOffer } from '../src/api/types';
import {
  AS_OF, comparison, eligibleOffer, noObservationOffer, observedPrice, oneOffer,
} from '../src/test/priceComparisonFixtures';

const origin = 'http://127.0.0.1:4173';
const image = 'https://images.example.test/detail.png';
const brand = { id: 2, name: 'Näidisbränd' };
const category = { id: 3, name: 'Piimatooted', slug: 'piimatooted' };

function product(id: number, overrides: Partial<ProductDetails> = {}): ProductDetails {
  return {
    id, name: id === 1 ? 'Näidis piim' : 'Näidis seemned', brand, category,
    quantity: 1, quantityUnit: 'L', packCount: 1, variableWeight: false,
    imageUrl: null, description: 'Sünteetiline näidistoote kirjeldus.', ...overrides,
  };
}

function offersForOne(): ProductPriceComparison {
  const offers: RetailerPriceOffer[] = [
    eligibleOffer({
      retailer: { id: 2, code: 'example-a', name: 'Näidispood A' },
      observedPrice: observedPrice({ partialCoverage: true, depositAmount: 0.1 }),
    }),
    eligibleOffer({
      listingId: 11, retailer: { id: 3, code: 'example-b', name: 'Näidispood B' },
      observedPrice: observedPrice({ unitPrice: 1.2345 }),
    }),
    eligibleOffer({
      listingId: 12, retailer: { id: 4, code: 'example-c', name: 'Näidispood C' },
      freshness: 'STALE', comparable: false, comparableSellingPrice: null, reasons: ['STALE'],
      observedAt: '2026-12-26T10:00:00Z', lastVerifiedAt: '2026-12-27T10:00:00Z',
      listingLastSeenAt: '2026-12-27T10:00:00Z',
      observedPrice: observedPrice({ sellingPrice: 0.5, availability: 'IN_STOCK', unitPrice: 0.5 }),
    }),
  ];
  return comparison({ offers, totalListings: 3, comparableOfferCount: 2, lowestComparableSellingPrice: 1.2345 });
}

function pageOf<T>(items: T[], url: URL) {
  const page = Number(url.searchParams.get('page'));
  const size = Number(url.searchParams.get('size'));
  const totalElements = items.length;
  const totalPages = Math.ceil(totalElements / size);
  return {
    items: items.slice(page * size, (page + 1) * size), page, size, totalElements, totalPages,
    hasNext: page + 1 < totalPages, hasPrevious: page > 0,
  };
}

interface Options {
  products?: ProductDetails[];
  comparisons?: Record<number, ProductPriceComparison>;
  firstPriceError?: { status: number; code: string };
}

/** All payloads in this suite are synthetic. All external traffic is intercepted. */
async function mockDetails(page: BrowserPage, options: Options = {}) {
  const requests: URL[] = [];
  const products = options.products ?? [product(1, { imageUrl: image }), product(2)];
  const comparisons = options.comparisons ?? { 1: offersForOne(), 2: comparison({ productId: 2 }) };
  let priceFailed = false;
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.href === image) {
      return route.fulfill({
        contentType: 'image/png',
        body: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGNMmFvBwMDAxMDAwMDAAAARjgF5U2CJCQAAAABJRU5ErkJggg==', 'base64'),
      });
    }
    if (url.origin !== origin) return route.abort();
    if (!url.pathname.startsWith('/api/')) return route.continue();
    requests.push(url);
    if (url.pathname === '/api/products') {
      const q = (url.searchParams.get('q') ?? '').trim().toLocaleLowerCase('et-EE');
      const brandId = url.searchParams.get('brandId');
      const categoryId = url.searchParams.get('categoryId');
      return route.fulfill({ json: pageOf(products.filter(p =>
        p.name.toLocaleLowerCase('et-EE').includes(q) &&
        (brandId === null || p.brand?.id === Number(brandId)) &&
        (categoryId === null || p.category?.id === Number(categoryId))), url) });
    }
    if (url.pathname === '/api/brands') return route.fulfill({ json: pageOf([brand], url) });
    if (url.pathname === '/api/categories') return route.fulfill({ json: pageOf([{ ...category, parentId: null }], url) });

    const match = /^\/api\/products\/(\d+)(\/prices)?$/.exec(url.pathname);
    if (match) {
      const id = Number(match[1]);
      const item = products.find(p => p.id === id);
      if (!item) return route.fulfill({ status: 404, json: { code: 'PRODUCT_NOT_FOUND', message: 'synthetic diagnostic' } });
      if (!match[2]) return route.fulfill({ json: item });
      if (options.firstPriceError && !priceFailed) {
        priceFailed = true;
        return route.fulfill({
          status: options.firstPriceError.status,
          json: { code: options.firstPriceError.code, message: 'synthetic diagnostic' },
        });
      }
      return route.fulfill({ json: comparisons[id] ?? comparison({ productId: id }) });
    }
    return route.fulfill({ status: 404, json: { code: 'NOT_FOUND' } });
  });
  return requests;
}

function requestPaths(requests: URL[]) {
  return requests.map(url => url.pathname);
}

async function assertNoHorizontalOverflow(page: BrowserPage) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
}

test('desktop navigation opens details and shows only eligible lowest prices, including ties', async ({ page }, testInfo) => {
  await page.setViewportSize({ width: 1440, height: 980 });
  const requests = await mockDetails(page);
  await page.goto('/');
  const card = page.getByRole('article', { name: 'Näidis piim' });
  await expect(card).toBeVisible();
  await card.getByRole('link', { name: 'Näidis piim' }).click();
  await expect(page).toHaveURL(/\/products\/1$/);
  await expect(page.getByRole('heading', { name: 'Näidis piim', level: 1 })).toBeVisible();
  const region = page.getByRole('region', { name: 'Hinnavõrdlus' });
  await expect(region.locator('.comparison-minimum')).toHaveText('1,2345 €');
  await expect(region.getByText('Madalaim hind on sama 2 pakkumisel.')).toBeVisible();
  const list = region.getByRole('list', { name: 'Poodide pakkumised' });
  await expect(list.getByRole('article')).toHaveCount(3);
  const a = list.getByRole('article', { name: 'Näidispood A' });
  const b = list.getByRole('article', { name: 'Näidispood B' });
  const c = list.getByRole('article', { name: 'Näidispood C' });
  await expect(a.getByText('Madalaim võrreldav hind')).toBeVisible();
  await expect(a.getByText('Osaline andmekattuvus')).toBeVisible();
  await expect(b.getByText('Madalaim võrreldav hind')).toBeVisible();
  await expect(c.getByText('Madalaim võrreldav hind')).toHaveCount(0);
  await expect(c.getByText('Aegunud')).toBeVisible();
  await expect(c.locator('.offer-amount strong')).toHaveText('0,50 €');
  await expect(c.getByText('Viimati salvestatud müügihind')).toBeVisible();
  await expect(region.getByText(/mitte reaalajas hindadel/)).toBeVisible();
  await expect(page.locator('.product-detail-panel img')).toHaveAttribute('src', image);
  await expect.poll(() => page.locator('.product-detail-panel img').evaluate(element =>
    element instanceof HTMLImageElement && element.complete && element.naturalWidth > 0)).toBe(true);
  expect(requestPaths(requests).slice(-2)).toEqual(['/api/products/1', '/api/products/1/prices']);
  await assertNoHorizontalOverflow(page);
  await page.screenshot({ path: testInfo.outputPath('comparison-desktop.png'), fullPage: true });
});

test('mobile layout keeps long product and retailer data and exact prices inside narrow viewports', async ({ page }, testInfo) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const longName = 'Näidistoode ' + 'vägapikatooteinfo'.repeat(10);
  const longRetailer = 'Näidispood ' + 'vägapikanimi'.repeat(10);
  const amount = 99_999_999.9999;
  const offer = eligibleOffer({
    retailer: { id: 2, code: 'long-example', name: longRetailer },
    comparableSellingPrice: amount, observedPrice: observedPrice({ sellingPrice: amount }),
  });
  const other = eligibleOffer({
    listingId: 11, comparable: false, comparableSellingPrice: null,
    reasons: ['PROMOTION_TERMS_UNCONFIRMED'],
    observedPrice: observedPrice({ promotionDescription: 'Näidistingimus ' + 'pikatingimus'.repeat(20) }),
  });
  await mockDetails(page, {
    products: [product(1, { name: longName, imageUrl: image })],
    comparisons: { 1: comparison({ totalListings: 2, comparableOfferCount: 1, lowestComparableSellingPrice: amount, offers: [offer, other] }) },
  });
  await page.goto('/products/1');
  const h1 = page.getByRole('heading', { name: longName, level: 1 });
  await expect(h1).toBeVisible();
  await expect(page.getByRole('article', { name: longRetailer })).toBeVisible();
  const headingBox = await h1.boundingBox();
  const imageBox = await page.locator('.product-detail-panel .product-card-media').boundingBox();
  expect(headingBox!.y).toBeLessThan(imageBox!.y);
  await assertNoHorizontalOverflow(page);
  await page.getByRole('link', { name: 'Hinnavõrdluse juurde' }).click();
  await expect(page.getByRole('region', { name: 'Hinnavõrdlus' })).toBeFocused();
  await page.screenshot({ path: testInfo.outputPath('comparison-mobile.png'), fullPage: true });
  await page.setViewportSize({ width: 320, height: 700 });
  await assertNoHorizontalOverflow(page);
  await expect(page.getByRole('button', { name: 'Värskenda võrdlust' })).toBeVisible();
  await expect(page.getByText('Kampaania tingimused on kinnitamata.')).toBeVisible();
});

test('direct URL and refresh load the same canonical product without discovery requests', async ({ page }) => {
  const requests = await mockDetails(page);
  await page.goto('/products/1');
  await expect(page.getByRole('heading', { name: 'Näidis piim', level: 1 })).toBeVisible();
  await expect(page.locator('.comparison-minimum')).toHaveText('1,2345 €');
  await expect(page).toHaveTitle('Näidis piim | HinnaRadar');
  await page.reload();
  await expect(page.locator('.comparison-minimum')).toHaveText('1,2345 €');
  expect(requestPaths(requests)).toEqual([
    '/api/products/1', '/api/products/1/prices', '/api/products/1', '/api/products/1/prices',
  ]);
});

test('keyboard navigation focuses main and the comparison landmark without replacing product details', async ({ page }) => {
  const requests = await mockDetails(page);
  await page.goto('/');
  const cardLink = page.getByRole('article', { name: 'Näidis piim' }).getByRole('link', { name: 'Näidis piim' });
  await cardLink.focus();
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { name: 'Näidis piim', level: 1 })).toBeVisible();
  await expect(page.getByRole('main')).toBeFocused();
  await expect(page.locator('.comparison-minimum')).toHaveText('1,2345 €');
  const jump = page.getByRole('link', { name: 'Hinnavõrdluse juurde' });
  await jump.focus();
  await page.keyboard.press('Enter');
  const region = page.getByRole('region', { name: 'Hinnavõrdlus' });
  await expect(region).toBeFocused();
  await expect(page).toHaveURL(/\/products\/1$/);
  await expect(region.getByRole('status')).toHaveText('Hinnavõrdlus laaditud. 2 / 3 pakkumist võrreldavad.');
  await region.getByRole('button', { name: 'Värskenda võrdlust' }).click();
  await expect(region.locator('.comparison-minimum')).toHaveText('1,2345 €');
  await expect(region).toBeFocused();
  expect(requestPaths(requests).filter(path => path === '/api/products/1')).toHaveLength(1);
  expect(requestPaths(requests).filter(path => path === '/api/products/1/prices')).toHaveLength(2);
});

test('returning to search retains the applied query, selected filters and unsubmitted edits', async ({ page }) => {
  const requests = await mockDetails(page);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 2' })).toBeVisible();
  await page.getByRole('searchbox').fill('piim');
  await expect(page.getByRole('combobox', { name: 'Bränd' })).toBeEnabled();
  await expect(page.getByRole('combobox', { name: 'Kategooria' })).toBeEnabled();
  await page.getByRole('combobox', { name: 'Bränd' }).selectOption('2');
  await page.getByRole('combobox', { name: 'Kategooria' }).selectOption('3');
  await page.getByRole('button', { name: /^Otsi$/ }).click();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 1' })).toBeVisible();
  await page.getByRole('searchbox').fill('piim uus');
  await page.getByRole('link', { name: 'Näidis piim' }).click();
  await expect(page.locator('.comparison-minimum')).toHaveText('1,2345 €');
  await page.goBack();
  await expect(page.getByRole('heading', { name: 'Leitud tooteid: 1' })).toBeVisible();
  await expect(page.getByRole('searchbox')).toHaveValue('piim uus');
  await expect(page.getByRole('combobox', { name: 'Bränd' })).toHaveValue('2');
  await expect(page.getByRole('combobox', { name: 'Kategooria' })).toHaveValue('3');
  await expect(page.getByText('Muudatuste rakendamiseks vajuta „Otsi”.')).toBeVisible();
  await expect.poll(() => requests.filter(url => url.pathname === '/api/products').length).toBe(3);
  expect(Object.fromEntries(requests.filter(url => url.pathname === '/api/products').at(-1)!.searchParams)).toEqual({
    page: '0', size: '20', q: 'piim', brandId: '2', categoryId: '3',
  });
});

test('price failure keeps product details and safely retries only comparison', async ({ page }) => {
  const requests = await mockDetails(page, { firstPriceError: { status: 503, code: 'PRIVATE_DIAGNOSTIC' } });
  await page.goto('/products/1');
  await expect(page.getByRole('heading', { name: 'Näidis piim', level: 1 })).toBeVisible();
  await expect(page.getByRole('alert')).toHaveText('Hindade laadimine ebaõnnestus.');
  await expect(page.getByText('synthetic diagnostic')).toHaveCount(0);
  await expect(page.locator('.comparison-minimum')).toHaveCount(0);
  await page.getByRole('button', { name: 'Proovi hindu uuesti' }).click();
  await expect(page.locator('.comparison-minimum')).toHaveText('1,2345 €');
  expect(requestPaths(requests)).toEqual(['/api/products/1', '/api/products/1/prices', '/api/products/1/prices']);
});

test('oversized comparison is an explicit error and never displays a partial minimum', async ({ page }) => {
  await mockDetails(page, { firstPriceError: { status: 409, code: 'COMPARISON_TOO_LARGE' } });
  await page.goto('/products/1');
  await expect(page.getByRole('alert')).toHaveText('Pakkumisi on täieliku võrdluse jaoks liiga palju.');
  await expect(page.locator('.comparison-minimum')).toHaveCount(0);
  await expect(page.getByRole('list', { name: 'Poodide pakkumised' })).toHaveCount(0);
  await expect(page.getByRole('heading', { name: 'Näidis piim', level: 1 })).toBeVisible();
});

test('distinguishes no listings, excluded listings and explicitly observed zero', async ({ page }) => {
  const zero = eligibleOffer({
    comparableSellingPrice: 0, observedPrice: observedPrice({ sellingPrice: 0 }),
  });
  await mockDetails(page, {
    products: [product(1), product(2), product(3, { name: 'Näidistoode 3' })],
    comparisons: {
      1: comparison(),
      2: { ...oneOffer(noObservationOffer()), productId: 2 },
      3: { ...oneOffer(zero), productId: 3 },
    },
  });
  await page.goto('/products/1');
  await expect(page.getByText('Sobitatud poepakkumisi ei leitud.')).toBeVisible();
  await expect(page.locator('.comparison-minimum')).toHaveText('Võrreldavat hinda ei leitud');
  await page.goto('/products/2');
  await expect(page.getByText('Hinnavaatlus puudub.')).toBeVisible();
  await expect(page.getByText('0 / 1 pakkumist võrreldavad', { exact: true })).toBeVisible();
  await expect(page.locator('.comparison-minimum')).toHaveText('Võrreldavat hinda ei leitud');
  await page.goto('/products/3');
  await expect(page.locator('.comparison-minimum')).toHaveText('0,00 €');
  await expect(page.getByRole('article').getByText('Madalaim võrreldav hind')).toBeVisible();
  await expect(page.locator('.comparison-summary-time time')).toHaveAttribute('datetime', AS_OF);
});

test('invalid and missing products do not request prices or discovery metadata', async ({ page }) => {
  const requests = await mockDetails(page);
  await page.goto('/products/0');
  await expect(page.getByRole('alert')).toHaveText('Toote aadress ei ole kehtiv.');
  expect(requests).toHaveLength(0);
  await page.goto('/products/999');
  await expect(page.getByRole('heading', { name: 'Toodet ei leitud' })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Hinnavõrdlus' })).toHaveCount(0);
  expect(requestPaths(requests)).toEqual(['/api/products/999']);
});
