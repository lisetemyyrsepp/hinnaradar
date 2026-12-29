import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Link, MemoryRouter, Route, Routes, useNavigate } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ProductDetails } from '../api/types';
import { App } from '../App';
import { comparison } from '../test/priceComparisonFixtures';
import { ProductDetailsPage } from './ProductDetailsPage';

function product(id = 1, overrides: Partial<ProductDetails> = {}): ProductDetails {
  return {
    id, name: 'Näidistoode ' + id,
    brand: { id: 2, name: 'Näidisbränd' }, category: { id: 3, name: 'Piimatooted', slug: 'piimatooted' },
    quantity: 0.4, quantityUnit: 'KG', packCount: 2, variableWeight: false,
    imageUrl: null, description: 'Näidistoote kirjeldus.', ...overrides,
  };
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function page(items: unknown[], url: URL) {
  return {
    items, page: Number(url.searchParams.get('page')), size: Number(url.searchParams.get('size')),
    totalElements: items.length, totalPages: items.length ? 1 : 0, hasNext: false, hasPrevious: false,
  };
}

const fetchMock = vi.fn<typeof fetch>();
type Handler = (url: URL, init?: RequestInit) => Response | Promise<Response>;
let handlers: Record<string, Handler>;

function requests(path: string) {
  return fetchMock.mock.calls
    .map(([input, init]) => ({ url: new URL(String(input), 'http://localhost'), init }))
    .filter(call => call.url.pathname === path);
}

function deferred() {
  let resolve!: (response: Response) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<Response>((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
}

function renderAt(path: string) {
  return render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>);
}

function TestRoutes() {
  return (
    <>
      <Link to="/products/2">Teine toode</Link>
      <Link to="/products/1">Esimene toode</Link>
      <Routes>
        <Route path="/products/:id" element={<ProductDetailsPage />} />
      </Routes>
    </>
  );
}

beforeEach(() => {
  handlers = {
    '/api/products/1': () => json(product()),
    '/api/products/2': () => json(product(2)),
    '/api/products/1/prices': () => json(comparison()),
    '/api/products/2/prices': () => json(comparison({ productId: 2 })),
    '/api/products/21/prices': () => json(comparison({ productId: 21 })),
    '/api/products': url => json(page([product()], url)),
    '/api/brands': url => json(page([product().brand], url)),
    '/api/categories': url => json(page([{ ...product().category, parentId: null }], url)),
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

describe('canonical product detail page', () => {
  it('loads the direct URL without requesting the catalogue or filters', async () => {
    renderAt('/products/1');
    expect(await screen.findByRole('heading', { name: 'Näidistoode 1', level: 1 })).toBeVisible();
    expect(screen.getByText('Näidisbränd')).toBeVisible();
    expect(screen.getByText('Piimatooted')).toBeVisible();
    expect(screen.getByText('400 g')).toBeVisible();
    expect(screen.getByText('2', { selector: 'dd' })).toBeVisible();
    expect(screen.getByText('Näidistoote kirjeldus.')).toBeVisible();
    expect(screen.getByRole('link', { name: 'Tagasi toodete juurde' })).toHaveAttribute('href', '/');
    expect(document.title).toBe('Näidistoode 1 | HinnaRadar');
    expect(requests('/api/products/1')).toHaveLength(1);
    expect(requests('/api/products')).toHaveLength(0);
    expect(requests('/api/brands')).toHaveLength(0);
    expect(requests('/api/categories')).toHaveLength(0);
  });

  it('jumps to the comparison landmark without changing the route or fetching again', async () => {
    const user = userEvent.setup();
    renderAt('/products/1');
    await screen.findByText('Sobitatud poepakkumisi ei leitud.');
    const jump = screen.getByRole('link', { name: 'Hinnavõrdluse juurde' });
    expect(jump).toHaveAttribute('href', '#price-comparison');
    jump.focus();
    await user.keyboard('{Enter}');
    expect(screen.getByRole('region', { name: 'Hinnavõrdlus' })).toHaveFocus();
    expect(requests('/api/products/1')).toHaveLength(1);
    expect(requests('/api/products/1/prices')).toHaveLength(1);
  });

  it('preserves unknown values and never derives a larger package quantity', async () => {
    handlers['/api/products/1'] = () => json(product(1, {
      brand: null, category: null, quantity: null, quantityUnit: null, packCount: 3,
      variableWeight: true, description: null,
    }));
    renderAt('/products/1');
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    expect(screen.getAllByText('Teadmata')).toHaveLength(3);
    expect(screen.getByText('3', { selector: 'dd' })).toBeVisible();
    expect(screen.getByText('Muutuv kaal')).toBeVisible();
    expect(screen.queryByRole('heading', { name: 'Kirjeldus' })).not.toBeInTheDocument();
  });

  it('shows literal description text rather than injecting markup', async () => {
    const description = '<img src=x onerror=alert(1)>\nNäidis';
    handlers['/api/products/1'] = () => json(product(1, { description }));
    const { container } = renderAt('/products/1');
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    const section = screen.getByRole('region', { name: 'Kirjeldus' });
    expect(section.querySelector('p')?.textContent).toBe(description);
    expect(container.querySelector('img')).toBeNull();
  });

  it('omits a blank description', async () => {
    handlers['/api/products/1'] = () => json(product(1, { description: '  \n' }));
    renderAt('/products/1');
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    expect(screen.queryByRole('heading', { name: 'Kirjeldus' })).not.toBeInTheDocument();
  });

  it('renders the supplied guarded image and replaces it on error', async () => {
    const url = 'https://images.example.test/product.png';
    handlers['/api/products/1'] = () => json(product(1, { imageUrl: url }));
    const { container } = renderAt('/products/1');
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    const img = container.querySelector('img');
    expect(img).toHaveAttribute('src', url);
    expect(img).toHaveAttribute('referrerpolicy', 'no-referrer');
    expect(img).toHaveAttribute('alt', '');
    if (img) fireEvent.error(img);
    expect(screen.getByText('Pilt puudub')).toBeVisible();
    expect(container.querySelector('img')).toBeNull();
  });

  it('does not render a rejected image URL', async () => {
    handlers['/api/products/1'] = () => json(product(1, { imageUrl: 'http://example.test/untrusted.png' }));
    const { container } = renderAt('/products/1');
    await screen.findByText('Pilt puudub');
    expect(container.querySelector('img')).toBeNull();
  });

  it('renders a loading status until the detail request settles', async () => {
    const pending = deferred();
    handlers['/api/products/1'] = () => pending.promise;
    renderAt('/products/1');
    expect(screen.getByRole('status')).toHaveTextContent('Toote andmete laadimine');
    expect(screen.getByRole('region', { name: 'Toote andmed' })).toHaveAttribute('aria-busy', 'true');
    await act(async () => pending.resolve(json(product())));
    expect(await screen.findByRole('heading', { name: 'Näidistoode 1' })).toBeVisible();
    expect(screen.getByRole('region', { name: 'Näidistoode 1' })).toHaveAttribute('aria-busy', 'false');
  });
});

describe('detail route failures and cancellation', () => {
  it.each(['/products/0', '/products/-1', '/products/abc', '/products/1.5', '/products/9007199254740992'])(
    'rejects malformed route %s without fetching', path => {
      renderAt(path);
      expect(screen.getByRole('heading', { name: 'Toodet ei leitud' })).toBeVisible();
      expect(screen.getByRole('alert')).toHaveTextContent('Toote aadress ei ole kehtiv.');
      expect(fetchMock).not.toHaveBeenCalled();
    },
  );

  it('distinguishes a backend 404 from a network or server failure', async () => {
    handlers['/api/products/1'] = () => json({ code: 'PRODUCT_NOT_FOUND', message: 'raw diagnostic' }, 404);
    renderAt('/products/1');
    expect(await screen.findByRole('heading', { name: 'Toodet ei leitud' })).toBeVisible();
    expect(screen.getByRole('alert')).toHaveTextContent('See toode puudub kataloogist.');
    expect(screen.queryByRole('button', { name: 'Proovi uuesti' })).not.toBeInTheDocument();
    expect(screen.queryByText('raw diagnostic')).not.toBeInTheDocument();
  });

  it('retries the same product and retains focus on a stable region', async () => {
    const user = userEvent.setup();
    handlers['/api/products/1'] = () => json({ message: 'secret' }, 503);
    renderAt('/products/1');
    expect(await screen.findByRole('alert')).toHaveTextContent('Toote andmete laadimine ebaõnnestus.');
    expect(screen.queryByText('secret')).not.toBeInTheDocument();
    const region = screen.getByRole('region', { name: 'Toote andmed' });
    handlers['/api/products/1'] = () => json(product());
    await user.click(screen.getByRole('button', { name: 'Proovi uuesti' }));
    expect(await screen.findByRole('heading', { name: 'Näidistoode 1' })).toBeVisible();
    expect(region).toHaveFocus();
    expect(requests('/api/products/1')).toHaveLength(2);
  });

  it('rejects a response referencing a different canonical product', async () => {
    handlers['/api/products/1'] = () => json(product(2));
    renderAt('/products/1');
    expect(await screen.findByRole('alert')).toHaveTextContent('Toote andmete laadimine ebaõnnestus.');
    expect(screen.queryByRole('heading', { name: 'Näidistoode 2' })).not.toBeInTheDocument();
  });

  it('aborts the previous product request during navigation and ignores late success', async () => {
    const user = userEvent.setup();
    const old = deferred();
    handlers['/api/products/1'] = () => old.promise;
    render(<MemoryRouter initialEntries={['/products/1']}><TestRoutes /></MemoryRouter>);
    await waitFor(() => expect(requests('/api/products/1')).toHaveLength(1));
    const signal = requests('/api/products/1')[0].init?.signal;
    await user.click(screen.getByRole('link', { name: 'Teine toode' }));
    expect(await screen.findByRole('heading', { name: 'Näidistoode 2' })).toBeVisible();
    expect(signal?.aborted).toBe(true);
    await act(async () => old.resolve(json(product())));
    expect(screen.queryByRole('heading', { name: 'Näidistoode 1' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Näidistoode 2' })).toBeVisible();
  });

  it('does not display the previous loaded product while a different ID is loading', async () => {
    const user = userEvent.setup();
    const pending = deferred();
    handlers['/api/products/2'] = () => pending.promise;
    render(<MemoryRouter initialEntries={['/products/1']}><TestRoutes /></MemoryRouter>);
    await screen.findByRole('heading', { name: 'Näidistoode 1' });
    await user.click(screen.getByRole('link', { name: 'Teine toode' }));
    expect(screen.getByRole('status')).toHaveTextContent('Toote andmete laadimine');
    expect(screen.queryByRole('heading', { name: 'Näidistoode 1' })).not.toBeInTheDocument();
    await act(async () => pending.resolve(json(product(2))));
    expect(await screen.findByRole('heading', { name: 'Näidistoode 2' })).toBeVisible();
  });

  it('cancels a pending detail request when leaving the route', async () => {
    const user = userEvent.setup();
    const old = deferred();
    handlers['/api/products/1'] = () => old.promise;
    renderAt('/products/1');
    await waitFor(() => expect(requests('/api/products/1')).toHaveLength(1));
    const signal = requests('/api/products/1')[0].init?.signal;
    await user.click(screen.getByRole('link', { name: 'Tagasi toodete juurde' }));
    await screen.findByRole('heading', { name: 'Toodete otsing' });
    expect(signal?.aborted).toBe(true);
    await act(async () => old.reject(new Error('late result')));
    expect(screen.queryByText('Toote andmete laadimine ebaõnnestus.')).not.toBeInTheDocument();
  });
});

function AppWithBack() {
  const navigate = useNavigate();
  return <><button onClick={() => navigate(-1)}>Brauseri tagasi</button><App /></>;
}

describe('catalogue and product details navigation', () => {
  it('opens the semantic card link and focuses the main landmark', async () => {
    const user = userEvent.setup();
    renderAt('/');
    const article = await screen.findByRole('article', { name: 'Näidistoode 1' });
    await user.click(within(article).getByRole('link', { name: 'Näidistoode 1' }));
    expect(await screen.findByRole('heading', { name: 'Näidistoode 1', level: 1 })).toBeVisible();
    expect(screen.getByRole('main')).toHaveFocus();
    expect(screen.queryByRole('searchbox')).not.toBeInTheDocument();
  });

  it('retains the selected results page on browser back', async () => {
    const user = userEvent.setup();
    handlers['/api/products'] = url => {
      const current = Number(url.searchParams.get('page'));
      const items = current === 0 ? Array.from({ length: 20 }, (_, i) => product(i + 1)) : [product(21)];
      return json({ items, page: current, size: 20, totalElements: 21, totalPages: 2,
        hasNext: current === 0, hasPrevious: current === 1 });
    };
    handlers['/api/products/21'] = () => json(product(21));
    render(<MemoryRouter initialEntries={['/']}><AppWithBack /></MemoryRouter>);
    await screen.findByText('Leht 1 / 2');
    await user.click(screen.getByRole('button', { name: 'Järgmine' }));
    await screen.findByText('Leht 2 / 2');
    await user.click(screen.getByRole('link', { name: 'Näidistoode 21' }));
    await screen.findByRole('heading', { name: 'Näidistoode 21', level: 1 });
    await user.click(screen.getByRole('button', { name: 'Brauseri tagasi' }));
    await screen.findByText('Leht 2 / 2');
    expect(screen.getByRole('article', { name: 'Näidistoode 21' })).toBeVisible();
    await waitFor(() => expect(requests('/api/products')).toHaveLength(3));
    expect(requests('/api/products').at(-1)?.url.searchParams.get('page')).toBe('1');
  });

  it('returns to the applied catalogue search and preserves unsubmitted edits and filters', async () => {
    const user = userEvent.setup();
    renderAt('/');
    await screen.findByRole('article', { name: 'Näidistoode 1' });
    await screen.findByRole('option', { name: 'Näidisbränd' });
    await screen.findByRole('option', { name: 'Piimatooted' });
    await user.type(screen.getByRole('searchbox'), 'piim');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Bränd' }), '2');
    await user.selectOptions(screen.getByRole('combobox', { name: 'Kategooria' }), '3');
    await user.click(screen.getByRole('button', { name: 'Otsi' }));
    await waitFor(() => expect(requests('/api/products')).toHaveLength(2));
    const article = await screen.findByRole('article', { name: 'Näidistoode 1' });
    await user.type(screen.getByRole('searchbox'), ' uus');
    await user.click(within(article).getByRole('link', { name: 'Näidistoode 1' }));
    await screen.findByRole('heading', { name: 'Näidistoode 1', level: 1 });
    expect(requests('/api/products')).toHaveLength(2);
    await user.click(screen.getByRole('link', { name: 'Tagasi toodete juurde' }));
    await screen.findByRole('article', { name: 'Näidistoode 1' });
    expect(screen.getByRole('searchbox')).toHaveValue('piim uus');
    expect(screen.getByRole('combobox', { name: 'Bränd' })).toHaveValue('2');
    expect(screen.getByRole('combobox', { name: 'Kategooria' })).toHaveValue('3');
    expect(screen.getByText('Muudatuste rakendamiseks vajuta „Otsi”.')).toBeVisible();
    await waitFor(() => expect(requests('/api/products')).toHaveLength(3));
    expect(Object.fromEntries(requests('/api/products').at(-1)!.url.searchParams)).toEqual({
      page: '0', size: '20', q: 'piim', brandId: '2', categoryId: '3',
    });
  });
});
