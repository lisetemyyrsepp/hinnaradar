import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { BrandSummary, CategoryOption, Page, ProductSummary } from '../api/types';
import { DiscoveryPage, useDiscoveryModel } from './DiscoveryPage';

function TestDiscoveryPage() {
  const model = useDiscoveryModel();
  return <MemoryRouter><DiscoveryPage model={model} /></MemoryRouter>;
}

function product(id: number, name = 'Näidistoode ' + id): ProductSummary {
  return {
    id, name, brand: { id: 2, name: 'Näidisbränd' },
    category: { id: 3, name: 'Piimatooted', slug: 'piimatooted' },
    quantity: 1, quantityUnit: 'L', packCount: 1, variableWeight: false, imageUrl: null,
  };
}

const brands: BrandSummary[] = [{ id: 2, name: 'Näidisbränd' }, { id: 4, name: 'Teine bränd' }];
const categories: CategoryOption[] = [
  { id: 3, name: 'Piimatooted', slug: 'piimatooted', parentId: null },
  { id: 5, name: 'Joogid', slug: 'joogid', parentId: null },
];

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function page<T>(items: T[], url: URL, totalElements = items.length): Page<T> {
  const page = Number(url.searchParams.get('page'));
  const size = Number(url.searchParams.get('size'));
  const totalPages = Math.ceil(totalElements / size);
  return { items, page, size, totalElements, totalPages, hasNext: page + 1 < totalPages, hasPrevious: page > 0 };
}

type Handler = (url: URL, init?: RequestInit) => Response | Promise<Response>;
const fetchMock = vi.fn<typeof fetch>();
let handlers: Record<string, Handler>;

function calls(path: string) {
  return fetchMock.mock.calls
    .map(([input, init]) => ({ url: new URL(String(input), 'http://localhost'), init }))
    .filter(call => call.url.pathname === path);
}

function latestParams() {
  const requests = calls('/api/products');
  return Object.fromEntries(requests[requests.length - 1].url.searchParams);
}

function deferredResponse() {
  let resolve!: (value: Response) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<Response>((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
}

function pagedProducts(url: URL) {
  const items = Array.from({ length: 21 }, (_, index) => product(index + 1));
  const index = Number(url.searchParams.get('page'));
  const size = Number(url.searchParams.get('size'));
  return json(page(items.slice(index * size, (index + 1) * size), url, items.length));
}

async function initialLoaded() {
  await screen.findByRole('heading', { name: 'Näidistoode 1' });
  await screen.findByRole('option', { name: 'Näidisbränd' });
  await screen.findByRole('option', { name: 'Piimatooted' });
}

beforeEach(() => {
  handlers = {
    '/api/products': url => json(page([product(1)], url)),
    '/api/brands': url => json(page(brands, url)),
    '/api/categories': url => json(page(categories, url)),
  };
  fetchMock.mockReset();
  fetchMock.mockImplementation(async (input, init) => {
    const url = new URL(String(input), 'http://localhost');
    const handler = handlers[url.pathname];
    if (!handler) throw new Error('Unexpected request: ' + url.pathname);
    return handler(url, init);
  });
  vi.stubGlobal('fetch', fetchMock);
});

afterEach(() => { vi.unstubAllGlobals(); });

describe('product discovery', () => {
  it('loads the initial catalogue and both independent metadata lists', async () => {
    render(<TestDiscoveryPage />);
    await initialLoaded();
    expect(screen.getByRole('heading', { name: 'Toodete otsing' })).toBeVisible();
    expect(screen.getByRole('searchbox', { name: 'Toote nimi' })).toBeVisible();
    expect(screen.getByRole('combobox', { name: 'Bränd' })).toHaveValue('');
    expect(screen.getByRole('combobox', { name: 'Kategooria' })).toHaveValue('');
    expect(screen.getByRole('heading', { name: 'Leitud tooteid: 1' })).toBeVisible();
    const list = screen.getByRole('list', { name: 'Tooted' });
    expect(within(list).getByText('Näidisbränd')).toBeVisible();
    expect(within(list).getByText('Piimatooted')).toBeVisible();
    expect(latestParams()).toEqual({ page: '0', size: '20' });
    expect(calls('/api/brands')[0].url.searchParams.get('size')).toBe('100');
    expect(calls('/api/categories')[0].url.searchParams.get('size')).toBe('100');
  });

  it('applies search and both selected filters only on submit', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    const q = 'õun & %_!';
    await user.type(screen.getByRole('searchbox'), q);
    await user.selectOptions(screen.getByRole('combobox', { name: 'Bränd' }), '2');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Kategooria' }), '3');
    expect(calls('/api/products')).toHaveLength(1);
    expect(screen.getByText('Muudatuste rakendamiseks vajuta „Otsi”.')).toBeVisible();
    handlers['/api/products'] = url => json(page([product(2, 'Otsitud õun')], url));
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByRole('heading', { name: 'Otsitud õun' });
    expect(latestParams()).toEqual({ page: '0', size: '20', q, brandId: '2', categoryId: '3' });
    expect(screen.queryByText('Muudatuste rakendamiseks vajuta „Otsi”.')).not.toBeInTheDocument();
  });

  it('supports keyboard submission', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    handlers['/api/products'] = url => json(page([product(2, 'Klaviatuuriga leitud')], url));
    await user.type(screen.getByRole('searchbox'), 'piim{Enter}');
    await screen.findByRole('heading', { name: 'Klaviatuuriga leitud' });
    expect(latestParams().q).toBe('piim');
  });

  it('shows a validation message without making a request for an overlong query', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'a'.repeat(201) } });
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Otsing võib sisaldada kuni 200 tähemärki.');
    expect(screen.getByRole('searchbox')).toHaveAttribute('aria-invalid', 'true');
    expect(calls('/api/products')).toHaveLength(1);
    expect(screen.getByRole('heading', { name: 'Näidistoode 1' })).toBeVisible();
  });

  it('clears form validation when the input is corrected', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'a'.repeat(201) } });
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'piim' } });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('searchbox')).toHaveAttribute('aria-invalid', 'false');
  });

  it('navigates between pages using the applied search rather than unsubmitted edits', async () => {
    handlers['/api/products'] = pagedProducts;
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    await user.type(screen.getByRole('searchbox'), 'piim');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByText('Leht 1 / 2');
    expect(screen.getByRole('button', { name: 'Eelmine' })).toBeDisabled();
    await user.clear(screen.getByRole('searchbox'));
    await user.type(screen.getByRole('searchbox'), 'uus otsing');
    await user.click(screen.getByRole('button', { name: 'Järgmine' }));
    await screen.findByRole('heading', { name: 'Näidistoode 21' });
    expect(latestParams()).toEqual({ page: '1', size: '20', q: 'piim' });
    expect(screen.getByRole('button', { name: 'Järgmine' })).toBeDisabled();
    expect(screen.getByRole('searchbox')).toHaveValue('uus otsing');
    await user.click(screen.getByRole('button', { name: 'Eelmine' }));
    await screen.findByText('Leht 1 / 2');
    expect(latestParams().page).toBe('0');
  });

  it('returns to page zero on search submission from another page', async () => {
    handlers['/api/products'] = pagedProducts;
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    await user.click(screen.getByRole('button', { name: 'Järgmine' }));
    await screen.findByRole('heading', { name: 'Näidistoode 21' });
    await user.selectOptions(screen.getByRole('combobox', { name: 'Bränd' }), '4');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByText('Leht 1 / 2');
    expect(latestParams()).toEqual({ page: '0', size: '20', brandId: '4' });
  });

  it('resets the input, selected filters and applied request together', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    await user.type(screen.getByRole('searchbox'), 'piim');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Bränd' }), '2');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Kategooria' }), '3');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    await user.click(screen.getByRole('button', { name: 'Tühjenda filtrid' }));
    await waitFor(() => expect(latestParams()).toEqual({ page: '0', size: '20' }));
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    expect(screen.getByRole('searchbox')).toHaveValue('');
    expect(screen.getByRole('combobox', { name: 'Bränd' })).toHaveValue('');
    expect(screen.getByRole('combobox', { name: 'Kategooria' })).toHaveValue('');
  });

  it('shows no-results state without claiming prices or retailer availability', async () => {
    handlers['/api/products'] = url => json(page([], url));
    render(<TestDiscoveryPage />);
    await screen.findByText('Tooteid ei leitud.');
    expect(screen.getByRole('heading', { name: 'Leitud tooteid: 0' })).toBeVisible();
    expect(screen.queryByRole('list', { name: 'Tooted' })).not.toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Tulemuste lehed' })).not.toBeInTheDocument();
  });

  it('handles a beyond-end page after catalogue data changes and offers a return', async () => {
    handlers['/api/products'] = pagedProducts;
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    handlers['/api/products'] = url => json(page(Number(url.searchParams.get('page')) === 0 ? [product(1)] : [], url, 1));
    await user.click(screen.getByRole('button', { name: 'Järgmine' }));
    await screen.findByText('Sellel lehel pole tooteid.');
    expect(screen.getByRole('button', { name: 'Järgmine' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Esimene leht' }));
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    expect(latestParams().page).toBe('0');
  });
});

describe('loading, failure and cancellation', () => {
  it('shows a loading state until the current request resolves', async () => {
    const pending = deferredResponse();
    handlers['/api/products'] = () => pending.promise;
    render(<TestDiscoveryPage />);
    expect(screen.getByText('Toodete laadimine…')).toBeVisible();
    expect(screen.queryByRole('list', { name: 'Tooted' })).not.toBeInTheDocument();
    await act(async () => pending.resolve(json(page([product(1)], calls('/api/products')[0].url))));
    await initialLoaded();
    expect(screen.queryByText('Toodete laadimine…')).not.toBeInTheDocument();
  });

  it('shows a safe product error and retries the same failed criteria', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    handlers['/api/products'] = () => json({ code: 'DIAGNOSTIC', message: 'private error message' }, 503);
    await user.type(screen.getByRole('searchbox'), 'piim');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByText('Toodete laadimine ebaõnnestus.');
    expect(screen.queryByText('private error message')).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Näidistoode 1' })).not.toBeInTheDocument();
    handlers['/api/products'] = url => json(page([product(2)], url));
    await user.click(screen.getByRole('button', { name: 'Proovi uuesti' }));
    await screen.findByRole('heading', { name: 'Näidistoode 2' });
    expect(latestParams().q).toBe('piim');
  });

  it('cancels a superseded request and ignores its late success even if fetch ignores abort', async () => {
    const user = userEvent.setup();
    const pending = deferredResponse();
    handlers['/api/products'] = url => url.searchParams.has('q')
      ? json(page([product(2, 'Uus tulemus')], url))
      : pending.promise;
    render(<TestDiscoveryPage />);
    await screen.findByRole('option', { name: 'Näidisbränd' });
    const first = calls('/api/products')[0];
    await user.type(screen.getByRole('searchbox'), 'uus');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await screen.findByRole('heading', { name: 'Uus tulemus' });
    expect(first.init?.signal?.aborted).toBe(true);
    await act(async () => pending.resolve(json(page([product(1, 'Vana tulemus')], first.url))));
    expect(screen.queryByRole('heading', { name: 'Vana tulemus' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Uus tulemus' })).toBeVisible();
  });

  it('does not show the old results while a newly applied search is loading', async () => {
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await initialLoaded();
    const pending = deferredResponse();
    handlers['/api/products'] = () => pending.promise;
    await user.type(screen.getByRole('searchbox'), 'uus');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    expect(screen.getByText('Toodete laadimine…')).toBeVisible();
    expect(screen.queryByRole('heading', { name: 'Näidistoode 1' })).not.toBeInTheDocument();
    const requests = calls('/api/products');
    await act(async () => pending.resolve(json(page([], requests[requests.length - 1].url))));
    await screen.findByText('Tooteid ei leitud.');
  });

  it('aborts all three pending requests when the route unmounts', async () => {
    const pending = deferredResponse();
    for (const path of Object.keys(handlers)) handlers[path] = () => pending.promise;
    const view = render(<TestDiscoveryPage />);
    expect(fetchMock).toHaveBeenCalledTimes(3);
    const requests = [...fetchMock.mock.calls];
    view.unmount();
    for (const [, init] of requests) expect(init?.signal?.aborted).toBe(true);
    await act(async () => pending.reject(new DOMException('Aborted', 'AbortError')));
  });
});

describe('metadata filter options', () => {
  it('keeps discovery usable if only the brand request fails and permits an independent retry', async () => {
    handlers['/api/brands'] = () => json({ message: 'internal' }, 500);
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    await screen.findByRole('option', { name: 'Piimatooted' });
    await screen.findByRole('button', { name: 'Proovi brände uuesti' });
    expect(screen.getByRole('combobox', { name: 'Bränd' })).toBeDisabled();
    expect(screen.getByRole('combobox', { name: 'Kategooria' })).toBeEnabled();
    handlers['/api/brands'] = url => json(page(brands, url));
    await user.click(screen.getByRole('button', { name: 'Proovi brände uuesti' }));
    await screen.findByRole('option', { name: 'Näidisbränd' });
    expect(calls('/api/products')).toHaveLength(1);
    expect(calls('/api/categories')).toHaveLength(1);
    expect(calls('/api/brands')).toHaveLength(2);
  });

  it('loads more brand options without losing a selection or automatically searching', async () => {
    const first = Array.from({ length: 100 }, (_, index) => ({ id: index + 1, name: 'Bränd ' + (index + 1) }));
    handlers['/api/brands'] = url => json(page(
      url.searchParams.get('page') === '0' ? first : [{ id: 101, name: 'Viimane bränd' }], url, 101,
    ));
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await screen.findByRole('option', { name: 'Bränd 2' });
    const select = screen.getByRole('combobox', { name: 'Bränd' });
    await user.selectOptions(select, '2');
    await user.click(screen.getByRole('button', { name: 'Laadi veel brände' }));
    await screen.findByRole('option', { name: 'Viimane bränd' });
    expect(select).toHaveValue('2');
    expect(within(select).getAllByRole('option')).toHaveLength(102);
    expect(screen.queryByRole('button', { name: 'Laadi veel brände' })).not.toBeInTheDocument();
    expect(calls('/api/products')).toHaveLength(1);
    expect(calls('/api/brands')[1].url.searchParams.get('page')).toBe('1');
  });

  it('retains the first metadata page and retries the failed second page', async () => {
    const first = Array.from({ length: 100 }, (_, index) => ({
      id: index + 1, name: 'Kategooria ' + (index + 1), slug: 'k-' + (index + 1), parentId: null,
    }));
    handlers['/api/categories'] = url => url.searchParams.get('page') === '0'
      ? json(page(first, url, 101))
      : json({ message: 'failure' }, 503);
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await screen.findByRole('option', { name: 'Kategooria 5' });
    const select = screen.getByRole('combobox', { name: 'Kategooria' });
    await user.selectOptions(select, '5');
    await user.click(screen.getByRole('button', { name: 'Laadi veel kategooriaid' }));
    await screen.findByRole('button', { name: 'Proovi kategooriaid uuesti' });
    expect(select).toHaveValue('5');
    expect(select).toBeEnabled();
    handlers['/api/categories'] = url => json(page([
      { id: 101, name: 'Viimane kategooria', slug: 'viimane', parentId: null },
    ], url, 101));
    await user.click(screen.getByRole('button', { name: 'Proovi kategooriaid uuesti' }));
    await screen.findByRole('option', { name: 'Viimane kategooria' });
    expect(select).toHaveValue('5');
    expect(calls('/api/categories').map(call => call.url.searchParams.get('page'))).toEqual(['0', '1', '1']);
  });

  it('deduplicates an option that appears on two pages after metadata changes', async () => {
    const first = Array.from({ length: 100 }, (_, index) => ({ id: index + 1, name: 'Bränd ' + (index + 1) }));
    handlers['/api/brands'] = url => json(page(
      url.searchParams.get('page') === '0' ? first : [{ id: 100, name: 'Bränd 100' }], url, 101,
    ));
    const user = userEvent.setup();
    render(<TestDiscoveryPage />);
    await screen.findByRole('button', { name: 'Laadi veel brände' });
    await user.click(screen.getByRole('button', { name: 'Laadi veel brände' }));
    await screen.findByText('Valikud võisid laadimise ajal muutuda. Värskenda lehte.');
    expect(screen.queryByRole('button', { name: 'Laadi veel brände' })).not.toBeInTheDocument();
    expect(calls('/api/brands')).toHaveLength(2);
    expect(screen.getAllByRole('option', { name: 'Bränd 100' })).toHaveLength(1);
  });
});
