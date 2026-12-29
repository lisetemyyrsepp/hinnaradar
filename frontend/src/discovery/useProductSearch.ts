import { useEffect, useState } from 'react';
import { searchProducts } from '../api/catalogue';
import type { Page, ProductSummary } from '../api/types';
import type { SearchRequest } from './searchState';

export type ProductSearchState =
  | { status: 'loading' }
  | { status: 'success'; page: Page<ProductSummary> }
  | { status: 'error' };

interface SearchSnapshot {
  request: SearchRequest;
  state: ProductSearchState;
}

/** The request object's identity is the revision, including explicit retry. */
export function useProductSearch(request: SearchRequest, enabled = true): ProductSearchState {
  const [snapshot, setSnapshot] = useState<SearchSnapshot | null>(null);

  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    void searchProducts(request, controller.signal).then(
      page => {
        if (!controller.signal.aborted) {
          setSnapshot({ request, state: { status: 'success', page } });
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setSnapshot({ request, state: { status: 'error' } });
        }
      },
    );
    return () => controller.abort();
  }, [request, enabled]);

  // A new submitted search must not display results from the previous request,
  // even before its effect starts. Ignore late responses after cleanup.
  return snapshot?.request === request ? snapshot.state : { status: 'loading' };
}
