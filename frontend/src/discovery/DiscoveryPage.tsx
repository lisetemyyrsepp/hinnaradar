import { useState } from 'react';
import type { FormEvent } from 'react';
import { listBrands, listCategories } from '../api/catalogue';
import { FilterSelect } from './FilterSelect';
import { ProductResults } from './ProductResults';
import { appliedSearch, canRequestPage, emptyDraft, initialSearch, validateDraft } from './searchState';
import type { SearchDraft } from './searchState';
import { useFilterOptions } from './useFilterOptions';
import { useProductSearch } from './useProductSearch';

export function useDiscoveryModel(enabled = true) {
  const [draft, setDraft] = useState(emptyDraft);
  const [request, setRequest] = useState(initialSearch);
  const [validationMessage, setValidationMessage] = useState<string | null>(null);
  const brands = useFilterOptions(listBrands, enabled);
  const categories = useFilterOptions(listCategories, enabled);
  const products = useProductSearch(request, enabled);

  function changeDraft<K extends keyof SearchDraft>(key: K, value: SearchDraft[K]) {
    setDraft(previous => ({ ...previous, [key]: value }));
    setValidationMessage(null);
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const error = validateDraft(draft);
    setValidationMessage(error);
    if (!error) setRequest(appliedSearch(draft));
  }

  function reset() {
    setDraft(emptyDraft());
    setValidationMessage(null);
    setRequest(initialSearch());
  }

  const unapplied = draft.q !== (request.q ?? '') ||
    draft.brandId !== (request.brandId === undefined ? '' : String(request.brandId)) ||
    draft.categoryId !== (request.categoryId === undefined ? '' : String(request.categoryId));

  return {
    draft, request, validationMessage, brands, categories, products, changeDraft, submit, reset, unapplied,
    selectPage(page: number) {
      if (canRequestPage(page, request.size)) setRequest(previous => ({ ...previous, page }));
    },
    retry() { setRequest(previous => ({ ...previous })); },
  };
}

export function DiscoveryPage({ model }: { model: ReturnType<typeof useDiscoveryModel> }) {
  const {
    draft, validationMessage, brands, categories, products, changeDraft, submit, reset, unapplied, selectPage, retry,
  } = model;
  return (
    <section aria-labelledby="discovery-title" className="discovery">
      <h1 id="discovery-title">Toodete otsing</h1>
      <form className="search-panel" role="search" aria-label="Toodete otsing" onSubmit={submit}>
        <div className="search-field">
          <label htmlFor="product-query">Toote nimi</label>
          <div className="search-input-row">
            <input id="product-query" name="q" type="search" placeholder="Otsi toodet"
              value={draft.q} onChange={event => changeDraft('q', event.target.value)}
              aria-invalid={validationMessage !== null}
              aria-describedby={validationMessage ? 'search-validation' : undefined} />
            <button className="primary-button" type="submit">Otsi</button>
          </div>
          {validationMessage && <p className="validation-message" id="search-validation" role="alert">{validationMessage}</p>}
        </div>
        <div className="filters-row">
          <FilterSelect id="brand-filter" label="Bränd" allLabel="Kõik brändid"
            moreLabel="Laadi veel brände" retryLabel="Proovi brände uuesti"
            value={draft.brandId} onChange={value => changeDraft('brandId', value)} options={brands} />
          <FilterSelect id="category-filter" label="Kategooria" allLabel="Kõik kategooriad"
            moreLabel="Laadi veel kategooriaid" retryLabel="Proovi kategooriaid uuesti"
            value={draft.categoryId} onChange={value => changeDraft('categoryId', value)} options={categories} />
          <div className="filter-actions">
            <button type="button" className="secondary-button" onClick={reset}>Tühjenda filtrid</button>
          </div>
        </div>
        {unapplied && !validationMessage && <p className="filter-hint">Muudatuste rakendamiseks vajuta „Otsi”.</p>}
      </form>
      <ProductResults state={products} onPage={selectPage} onRetry={retry} />
    </section>
  );
}
