import { useRef } from 'react';
import type { Page, ProductSummary } from '../api/types';
import { canRequestPage } from './searchState';
import { ProductCard } from './ProductCard';
import type { ProductSearchState } from './useProductSearch';

const numberFormat = new Intl.NumberFormat('et-EE');

interface Props {
  state: ProductSearchState;
  onPage: (page: number) => void;
  onRetry: () => void;
}

function ProductList({ items }: { items: ProductSummary[] }) {
  return (
    <ul className="product-list" role="list" aria-label="Tooted">
      {items.map(product => (
        <ProductCard key={product.id} product={product} />
      ))}
    </ul>
  );
}

function Pagination({ page, onPage }: { page: Page<ProductSummary>; onPage: (page: number) => void }) {
  const nextAllowed = page.hasNext && canRequestPage(page.page + 1, page.size);
  const title = page.page < page.totalPages
    ? 'Leht ' + numberFormat.format(page.page + 1) + ' / ' + numberFormat.format(page.totalPages)
    : 'Leht ' + numberFormat.format(page.page + 1);
  if (!page.hasNext && !page.hasPrevious) return null;
  return (
    <>
      <nav className="pagination" aria-label="Tulemuste lehed">
        <button type="button" className="secondary-button" disabled={!page.hasPrevious}
          onClick={() => onPage(page.page - 1)}>Eelmine</button>
        <span aria-current="page">{title}</span>
        <button type="button" className="secondary-button" disabled={!nextAllowed}
          onClick={() => onPage(page.page + 1)}>Järgmine</button>
      </nav>
      {page.hasNext && !nextAllowed && (
        <p className="notice">Päringupiirang on saavutatud. Rohkemate tulemuste leidmiseks täpsusta otsingut.</p>
      )}
    </>
  );
}

export function ProductResults({ state, onPage, onRetry }: Props) {
  const results = useRef<HTMLElement>(null);

  function navigate(page: number) {
    // Pagination controls are replaced while loading; keep keyboard focus
    // on the stable results landmark instead of losing it to the document body.
    results.current?.focus();
    onPage(page);
  }

  function retry() {
    results.current?.focus();
    onRetry();
  }

  return (
    <section
      ref={results}
      aria-label="Otsingutulemused"
      aria-busy={state.status === 'loading'}
      tabIndex={-1}
      className="results"
    >
      {state.status === 'loading' && (
        <p className="notice" role="status">Toodete laadimine…</p>
      )}
      {state.status === 'error' && (
        <div className="notice error-notice">
          <p role="alert">Toodete laadimine ebaõnnestus.</p>
          <button type="button" className="secondary-button" onClick={retry}>Proovi uuesti</button>
        </div>
      )}
      {state.status === 'success' && (
        <>
          <h2 className="results-heading" aria-live="polite" aria-atomic="true">Leitud tooteid: {numberFormat.format(state.page.totalElements)}</h2>
          {state.page.items.length === 0 ? (
            <div className="notice">
              <p>{state.page.totalElements === 0 ? 'Tooteid ei leitud.' : 'Sellel lehel pole tooteid.'}</p>
              {state.page.page > 0 && (
                <button type="button" className="secondary-button" onClick={() => navigate(0)}>Esimene leht</button>
              )}
            </div>
          ) : <ProductList items={state.page.items} />}
          <Pagination page={state.page} onPage={navigate} />
        </>
      )}
    </section>
  );
}
