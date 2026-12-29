import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from '../App';
import { PriceComparisonSection } from './PriceComparisonSection';
import {
  AS_OF, OBSERVED_AT, VERIFIED_AT, comparison, eligibleOffer, noObservationOffer, observedPrice, oneOffer,
} from '../test/priceComparisonFixtures';
import type { ProductDetails, RetailerPriceOffer } from '../api/types';

const fetchMock = vi.fn<typeof fetch>();
function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}
function reply(body: unknown, status = 200) {
  fetchMock.mockResolvedValueOnce(json(body, status));
}
function deferred() {
  let resolve!: (response: Response) => void;
  const promise = new Promise<Response>(yes => { resolve = yes; });
  return { promise, resolve };
}
function section(id = 1) {
  return <PriceComparisonSection key={id} productId={id} />;
}
function field(article: HTMLElement, label: string) {
  return within(article).getByText(label, { selector: 'dt' }).parentElement?.querySelector('dd');
}
function excluded(overrides: Partial<RetailerPriceOffer> = {}): RetailerPriceOffer {
  return eligibleOffer({
    comparable: false, comparableSellingPrice: null,
    reasons: ['PACKAGE_CONTEXT_UNKNOWN'], ...overrides,
  });
}
beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
});
afterEach(() => { vi.unstubAllGlobals(); });

describe('comparison summary and eligible offers', () => {
  it('renders the server summary, precise amount, verification timestamp and stored-price caveat', async () => {
    reply(oneOffer());
    render(section());
    const region = screen.getByRole('region', { name: 'Hinnavõrdlus' });
    const offer = await within(region).findByRole('article', { name: 'Näidispood' });
    expect(within(region).getByText('1 / 1 pakkumist võrreldavad')).toBeVisible();
    expect(region.querySelector('.comparison-minimum')).toHaveTextContent('1,2345 €');
    expect(within(offer).getByText('Madalaim võrreldav hind')).toBeVisible();
    expect(within(offer).getByText('Pakendihind')).toBeVisible();
    expect(field(offer, 'Ühikuhind')).toHaveTextContent('1,2345 € / l');
    expect(field(offer, 'Salvestatud saadavus')).toHaveTextContent('Laos');
    expect(field(offer, 'Viimati kontrollitud')?.querySelector('time')).toHaveAttribute('datetime', VERIFIED_AT);
    expect(field(offer, 'Vaatluse aeg')?.querySelector('time')).toHaveAttribute('datetime', OBSERVED_AT);
    expect(region.querySelector('.comparison-summary-time time')).toHaveAttribute('datetime', AS_OF);
    expect(within(region).getByText('24 h')).toBeVisible();
    expect(within(region).getByText(/mitte reaalajas hindadel/)).toBeVisible();
    expect(region).toHaveAttribute('aria-busy', 'false');
    expect(fetchMock).toHaveBeenCalledWith('/api/products/1/prices', expect.objectContaining({ method: 'GET' }));
  });

  it('highlights all equal lowest eligible listings, never a lower stale observed price', async () => {
    const offers = [
      eligibleOffer(),
      eligibleOffer({ listingId: 11, retailer: { id: 8, code: 'second', name: 'Teine pood' } }),
      excluded({
        listingId: 12, retailer: { id: 9, code: 'other', name: 'Kolmas pood' },
        freshness: 'STALE', reasons: ['STALE'],
        observedPrice: observedPrice({ sellingPrice: 0.5 }),
      }),
    ];
    reply(comparison({ totalListings: 3, comparableOfferCount: 2, lowestComparableSellingPrice: 1.2345, offers }));
    render(section());
    const list = await screen.findByRole('list', { name: 'Poodide pakkumised' });
    const articles = within(list).getAllByRole('article');
    expect(articles).toHaveLength(3);
    expect(articles.map(a => a.querySelector('h3')?.textContent)).toEqual(['Näidispood', 'Teine pood', 'Kolmas pood']);
    expect(within(articles[0]).getByText('Madalaim võrreldav hind')).toBeVisible();
    expect(within(articles[1]).getByText('Madalaim võrreldav hind')).toBeVisible();
    expect(within(articles[2]).queryByText('Madalaim võrreldav hind')).not.toBeInTheDocument();
    expect(within(articles[2]).getByText('Ei ole võrreldav')).toBeVisible();
    expect(within(articles[2]).getByText('Aegunud')).toBeVisible();
    expect(within(articles[2]).getByText('Viimati salvestatud müügihind')).toBeVisible();
    expect(articles[2].querySelector('.offer-amount strong')).toHaveTextContent('0,50 €');
    expect(screen.getByText('2 / 3 pakkumist võrreldavad')).toBeVisible();
    expect(screen.getByText('Madalaim hind on sama 2 pakkumisel.')).toBeVisible();
  });

  it('retains multiple matched listings from one retailer rather than collapsing them', async () => {
    reply(comparison({
      totalListings: 2, comparableOfferCount: 2, lowestComparableSellingPrice: 1.2345,
      offers: [eligibleOffer(), eligibleOffer({ listingId: 11 })],
    }));
    render(section());
    expect(await screen.findAllByRole('article', { name: 'Näidispood' })).toHaveLength(2);
    expect(screen.getByText('2 / 2 pakkumist võrreldavad')).toBeVisible();
  });

  it('distinguishes explicit zero from no comparable amount', async () => {
    reply(oneOffer(eligibleOffer({ comparableSellingPrice: 0, observedPrice: observedPrice({ sellingPrice: 0 }) })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(offer.querySelector('.offer-amount strong')).toHaveTextContent('0,00 €');
    expect(within(offer).getByText('Madalaim võrreldav hind')).toBeVisible();
    expect(screen.queryByText('Võrreldavat hinda ei leitud')).not.toBeInTheDocument();
  });

  it('shows no-listings data only after a successful empty comparison', async () => {
    reply(comparison());
    render(section());
    expect(await screen.findByText('Sobitatud poepakkumisi ei leitud.')).toBeVisible();
    expect(screen.getByText('0 / 0 pakkumist võrreldavad')).toBeVisible();
    expect(screen.getByText('Võrreldavat hinda ei leitud')).toBeVisible();
    expect(document.querySelector('.comparison-summary')).toHaveClass('comparison-summary-empty');
    expect(screen.queryByRole('list', { name: 'Poodide pakkumised' })).not.toBeInTheDocument();
    expect(screen.queryByText(/0,00 €/)).not.toBeInTheDocument();
  });

  it('shows partial coverage even when an offer is eligible', async () => {
    reply(oneOffer(eligibleOffer({ observedPrice: observedPrice({ partialCoverage: true }) })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(within(offer).getByText('Osaline andmekattuvus')).toBeVisible();
    expect(within(offer).getByText('Madalaim võrreldav hind')).toBeVisible();
  });
});

describe('excluded and historical context', () => {
  it('keeps regular, loyalty, unit and deposit amounts separate, never substitutes them for missing selling price', async () => {
    reply(oneOffer(excluded({
      reasons: ['MISSING_SELLING_PRICE'],
      observedPrice: observedPrice({ sellingPrice: null, regularPrice: 2, loyaltyPrice: 0.5, unitPrice: 1, depositAmount: 0.1 }),
    })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(offer.querySelector('.offer-amount strong')).toHaveTextContent('Teadmata');
    expect(field(offer, 'Tavahind')).toHaveTextContent('2,00 €');
    expect(field(offer, 'Kliendihind')).toHaveTextContent('0,50 €');
    expect(field(offer, 'Ühikuhind')).toHaveTextContent('1,00 € / l');
    expect(field(offer, 'Pant')).toHaveTextContent('0,10 €');
    expect(within(offer).getByText('Müügihind puudub.')).toBeVisible();
    expect(screen.getByText('Võrreldavat hinda ei leitud')).toBeVisible();
    expect(screen.getByText('0 / 1 pakkumist võrreldavad')).toBeVisible();
  });

  it('keeps unknown deposits and units unknown, and does not infer a package count', async () => {
    reply(oneOffer(excluded({
      observedPrice: observedPrice({ packCount: null, quantity: null, quantityUnit: null, unitPrice: null, unitPriceUnit: null, depositAmount: null }),
    })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(field(offer, 'Pant')).toHaveTextContent('Teadmata');
    expect(field(offer, 'Ühikuhind')).toHaveTextContent('Teadmata');
    expect(field(offer, 'Salvestatud kogus')).toHaveTextContent('Teadmata');
    expect(field(offer, 'Salvestatud pakke')).toHaveTextContent('Teadmata');
    expect(within(offer).getByText('Pakendi andmed on puudulikud.')).toBeVisible();
  });

  it('shows historical out-of-stock status and all backend exclusion reasons', async () => {
    reply(oneOffer(excluded({
      reasons: ['UNAVAILABLE', 'LATER_SEEN_WITHOUT_PRICE_VERIFICATION', 'PACKAGE_CONTEXT_MISMATCH'],
      observedPrice: observedPrice({ availability: 'OUT_OF_STOCK' }),
    })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(field(offer, 'Salvestatud saadavus')).toHaveTextContent('Laost otsas');
    expect(within(offer).getByText('Toode ei olnud vaatluse ajal saadaval.')).toBeVisible();
    expect(within(offer).getByText('Toodet nähti hiljem ilma hinda kinnitamata.')).toBeVisible();
    expect(within(offer).getByText('Pakendi andmed ei ühti.')).toBeVisible();
    expect(within(offer).queryByText('Madalaim võrreldav hind')).not.toBeInTheDocument();
  });

  it('shows conditional terms as stored plain text, not a confirmed applicable discount', async () => {
    const description = '<script>untrusted text</script>';
    reply(oneOffer(excluded({
      reasons: ['PROMOTION_TERMS_UNCONFIRMED'],
      observedPrice: observedPrice({ promotionDescription: description, promotionStartAt: AS_OF, promotionEndAt: null }),
    })));
    const { container } = render(section());
    const offer = await screen.findByRole('article');
    expect(within(offer).getByText(description)).toBeVisible();
    expect(container.querySelector('script')).toBeNull();
    expect(within(offer).getByText('Kampaania tingimused on kinnitamata.')).toBeVisible();
    expect(field(offer, 'Kampaania algus (salvestatud)')?.querySelector('time')).toHaveAttribute('datetime', AS_OF);
    expect(field(offer, 'Kampaania lõpp (salvestatud)')).toHaveTextContent('Teadmata');
  });

  it('shows non-package selling prices only with the explicit observed basis', async () => {
    reply(oneOffer(excluded({
      reasons: ['UNSUPPORTED_PRICE_BASIS', 'UNSUPPORTED_CURRENCY'],
      observedPrice: observedPrice({ priceBasis: 'KG', currency: 'USD' }),
    })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(offer.querySelector('.offer-amount strong')).toHaveTextContent('1,2345 USD / kg');
    expect(within(offer).getByText('Hind ei ole võrreldav pakendihind.')).toBeVisible();
    expect(within(offer).queryByText('Pakendihind')).not.toBeInTheDocument();
  });

  it('does not display a negative stored selling amount as a usable price', async () => {
    reply(oneOffer(excluded({
      reasons: ['INVALID_SELLING_PRICE'], observedPrice: observedPrice({ sellingPrice: -0.5 }),
    })));
    render(section());
    const offer = await screen.findByRole('article');
    expect(offer.querySelector('.offer-amount strong')).toHaveTextContent('Teadmata');
    expect(within(offer).getByText('Müügihind ei ole kehtiv.')).toBeVisible();
    expect(within(offer).queryByText(/-0,50/)).not.toBeInTheDocument();
  });

  it('distinguishes an active listing without observations from an empty listing set', async () => {
    reply(oneOffer(noObservationOffer()));
    render(section());
    const offer = await screen.findByRole('article');
    expect(within(offer).getByText('Hinnavaatlus puudub.')).toBeVisible();
    expect(within(offer).getByText('Värskus teadmata')).toBeVisible();
    expect(within(offer).queryByText('Salvestatud saadavus')).not.toBeInTheDocument();
    expect(within(offer).queryByText('Viimati kontrollitud')).not.toBeInTheDocument();
    expect(screen.queryByText('Sobitatud poepakkumisi ei leitud.')).not.toBeInTheDocument();
  });

  it.each(['IDENTITY_MISMATCH', 'IDENTITY_UNCONFIRMED'] as const)(
    'does not disclose observation context or link on %s', async reason => {
      reply(oneOffer(noObservationOffer({ reasons: [reason] })));
      render(section());
      const offer = await screen.findByRole('article');
      expect(within(offer).queryByRole('link')).not.toBeInTheDocument();
      expect(within(offer).queryByText('Salvestatud kogus')).not.toBeInTheDocument();
      expect(within(offer).queryByText('Vaatluse aeg')).not.toBeInTheDocument();
      expect(offer.querySelector('.offer-amount strong')).toHaveTextContent('Teadmata');
    },
  );

  it('offers the supplied guarded HTTPS link with no referrer and no opener', async () => {
    reply(oneOffer());
    render(section());
    const link = await screen.findByRole('link', { name: /Vaata poes/ });
    expect(link).toHaveAttribute('href', 'https://example.com/product/10');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it.each([null, 'javascript:alert(1)', 'http://example.test', 'https://user@example.com', 'https://127.0.0.1', 'https://example.com:8443'])(
    'does not render a missing or rejected external link %s', async productUrl => {
      reply(oneOffer(eligibleOffer({ productUrl })));
      render(section());
      const offer = await screen.findByRole('article');
      expect(within(offer).queryByRole('link')).not.toBeInTheDocument();
    },
  );
});

describe('price loading, failures and refresh', () => {
  it('updates a stable live region when the comparison finishes loading', async () => {
    const pending = deferred();
    fetchMock.mockReturnValueOnce(pending.promise);
    render(section());
    const status = screen.getByRole('status');
    expect(status).toHaveAttribute('aria-live', 'polite');
    expect(status).toHaveTextContent('Hindade laadimine');
    await act(async () => pending.resolve(json(oneOffer())));
    await screen.findByRole('article');
    expect(screen.getByRole('status')).toBe(status);
    expect(status).toHaveTextContent('Hinnavõrdlus laaditud. 1 / 1 pakkumist võrreldavad.');
    expect(status).toHaveClass('sr-only');
  });

  it('does not represent loading as zero offers or a zero minimum', async () => {
    const pending = deferred();
    fetchMock.mockReturnValueOnce(pending.promise);
    render(section());
    expect(screen.getByRole('status')).toHaveTextContent('Hindade laadimine');
    expect(screen.getByRole('region', { name: 'Hinnavõrdlus' })).toHaveAttribute('aria-busy', 'true');
    expect(screen.queryByText('Võrreldavat hinda ei leitud')).not.toBeInTheDocument();
    await act(async () => pending.resolve(json(comparison())));
    await screen.findByText('Sobitatud poepakkumisi ei leitud.');
  });

  it.each([
    [503, 'PRIVATE_DIAGNOSTIC', 'Hindade laadimine ebaõnnestus.'],
    [409, 'COMPARISON_TOO_LARGE', 'Pakkumisi on täieliku võrdluse jaoks liiga palju.'],
    [404, 'PRODUCT_NOT_FOUND', 'Selle toote hinnavõrdlus ei ole enam saadaval.'],
  ] as const)('shows a safe error for HTTP %s, not an empty or partial comparison', async (status, code, message) => {
    reply({ code, message: 'raw secret' }, status);
    render(section());
    expect(await screen.findByRole('alert')).toHaveTextContent(message);
    expect(screen.queryByText('raw secret')).not.toBeInTheDocument();
    expect(screen.queryByText('Võrreldavat hinda ei leitud')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Proovi hindu uuesti' })).toBeVisible();
  });

  it('rejects a malformed price payload without displaying an incorrect minimum', async () => {
    reply({ ...oneOffer(), lowestComparableSellingPrice: 0.01 });
    render(section());
    expect(await screen.findByRole('alert')).toHaveTextContent('Hindade laadimine ebaõnnestus.');
    expect(screen.queryByRole('article')).not.toBeInTheDocument();
  });

  it('retries the same product and retains focus', async () => {
    const user = userEvent.setup();
    reply({}, 503);
    reply(oneOffer());
    render(section());
    await screen.findByRole('alert');
    const region = screen.getByRole('region', { name: 'Hinnavõrdlus' });
    await user.click(screen.getByRole('button', { name: 'Proovi hindu uuesti' }));
    await screen.findByRole('article');
    expect(region).toHaveFocus();
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual(['/api/products/1/prices', '/api/products/1/prices']);
  });

  it('refreshes the full comparison without retaining an outdated minimum while loading', async () => {
    const user = userEvent.setup();
    const pending = deferred();
    reply(oneOffer());
    fetchMock.mockReturnValueOnce(pending.promise);
    render(section());
    await screen.findByRole('article');
    await user.click(screen.getByRole('button', { name: 'Värskenda võrdlust' }));
    expect(screen.getByRole('status')).toHaveTextContent('Hindade laadimine');
    expect(screen.queryByRole('article')).not.toBeInTheDocument();
    await act(async () => pending.resolve(json(comparison())));
    expect(await screen.findByText('Sobitatud poepakkumisi ei leitud.')).toBeVisible();
  });

  it('aborts the prior product comparison and ignores a late response', async () => {
    const pending = deferred();
    fetchMock.mockReturnValueOnce(pending.promise);
    reply(comparison({ productId: 2 }));
    const { rerender } = render(section(1));
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    const signal = fetchMock.mock.calls[0][1]?.signal;
    rerender(section(2));
    await screen.findByText('Sobitatud poepakkumisi ei leitud.');
    expect(signal?.aborted).toBe(true);
    await act(async () => pending.resolve(json(oneOffer())));
    expect(screen.queryByRole('article')).not.toBeInTheDocument();
    expect(screen.getByText('0 / 0 pakkumist võrreldavad')).toBeVisible();
  });
});

const product: ProductDetails = {
  id: 1, name: 'Näidistoode', brand: null, category: null,
  quantity: 1, quantityUnit: 'L', packCount: 1, variableWeight: false, imageUrl: null, description: null,
};
describe('integration with the product detail route', () => {
  it('requests prices only after identifying the canonical product', async () => {
    const pending = deferred();
    fetchMock.mockReturnValueOnce(pending.promise);
    reply(oneOffer());
    render(<MemoryRouter initialEntries={['/products/1']}><App /></MemoryRouter>);
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual(['/api/products/1']);
    expect(screen.queryByRole('region', { name: 'Hinnavõrdlus' })).not.toBeInTheDocument();
    await act(async () => pending.resolve(json(product)));
    await screen.findByRole('article', { name: 'Näidispood' });
    expect(screen.getByRole('heading', { name: 'Näidistoode', level: 1 })).toBeVisible();
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual(['/api/products/1', '/api/products/1/prices']);
  });

  it('keeps product details visible on comparison error and retries only prices', async () => {
    const user = userEvent.setup();
    reply(product);
    reply({}, 503);
    reply(oneOffer());
    render(<MemoryRouter initialEntries={['/products/1']}><App /></MemoryRouter>);
    await screen.findByRole('alert');
    expect(screen.getByRole('heading', { name: 'Näidistoode', level: 1 })).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Proovi hindu uuesti' }));
    await screen.findByRole('article');
    expect(screen.getByRole('heading', { name: 'Näidistoode', level: 1 })).toBeVisible();
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual([
      '/api/products/1', '/api/products/1/prices', '/api/products/1/prices',
    ]);
  });

  it('does not request prices for a missing product', async () => {
    reply({ code: 'PRODUCT_NOT_FOUND' }, 404);
    render(<MemoryRouter initialEntries={['/products/1']}><App /></MemoryRouter>);
    await screen.findByRole('heading', { name: 'Toodet ei leitud' });
    expect(screen.queryByRole('region', { name: 'Hinnavõrdlus' })).not.toBeInTheDocument();
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual(['/api/products/1']);
  });

  it('cancels the comparison on leaving the detail route', async () => {
    const user = userEvent.setup();
    const pending = deferred();
    reply(product);
    fetchMock.mockReturnValueOnce(pending.promise);
    fetchMock.mockImplementation(async input => {
      const url = new URL(String(input), 'http://localhost');
      return json({ items: [], page: Number(url.searchParams.get('page')), size: Number(url.searchParams.get('size')),
        totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false });
    });
    render(<MemoryRouter initialEntries={['/products/1']}><App /></MemoryRouter>);
    await screen.findByText('Hindade laadimine…');
    const signal = fetchMock.mock.calls[1][1]?.signal;
    await user.click(screen.getByRole('link', { name: 'Tagasi toodete juurde' }));
    await screen.findByText('Tooteid ei leitud.');
    expect(signal?.aborted).toBe(true);
    await act(async () => pending.resolve(json(oneOffer())));
    expect(screen.queryByRole('region', { name: 'Hinnavõrdlus' })).not.toBeInTheDocument();
  });
});
