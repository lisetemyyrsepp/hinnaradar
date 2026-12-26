import { expect, test } from '@playwright/test';
import type { APIResponse, Response as BrowserResponse } from '@playwright/test';
import { localBackendOrigin } from '../localBackendOrigin';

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
