import { useEffect, useState } from 'react';
import { MAX_PAGE_SIZE } from '../api/catalogue';
import type { Page, PageParams } from '../api/types';
import { canRequestPage } from './searchState';

type FilterOption = { id: number; name: string };
type FetchOptions<T> = (params: PageParams, signal?: AbortSignal) => Promise<Page<T>>;
type Request = { page: number };

interface Snapshot<T> {
  request: Request;
  status: 'success' | 'error';
  items: T[];
  lastPage: Page<T> | null;
}

function mergeById<T extends FilterOption>(previous: T[], next: T[]): T[] {
  const items = new Map(previous.map(item => [item.id, item]));
  for (const item of next) {
    if (!items.has(item.id)) items.set(item.id, item);
  }
  return Array.from(items.values());
}

/** Bounded, explicitly paginated filter metadata; pages are not search facets. */
export function useFilterOptions<T extends FilterOption>(fetchPage: FetchOptions<T>, enabled = true) {
  const [request, setRequest] = useState<Request>({ page: 0 });
  const [snapshot, setSnapshot] = useState<Snapshot<T> | null>(null);

  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    void fetchPage({ page: request.page, size: MAX_PAGE_SIZE }, controller.signal).then(
      page => {
        if (!controller.signal.aborted) {
          setSnapshot(previous => ({
            request,
            status: 'success',
            items: mergeById(request.page === 0 ? [] : previous?.items ?? [], page.items),
            lastPage: page,
          }));
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setSnapshot(previous => ({
            request,
            status: 'error',
            items: previous?.items ?? [],
            lastPage: previous?.lastPage ?? null,
          }));
        }
      },
    );
    return () => controller.abort();
  }, [fetchPage, request, enabled]);

  const status = snapshot?.request === request ? snapshot.status : 'loading';
  const lastPage = snapshot?.lastPage ?? null;
  const hasMore = lastPage?.hasNext ?? false;
  const limited = hasMore && lastPage !== null && !canRequestPage(lastPage.page + 1, lastPage.size);
  const items = snapshot?.items ?? [];
  const incomplete = status === 'success' && !hasMore && lastPage !== null &&
    items.length !== lastPage.totalElements;

  return {
    status,
    items,
    hasMore,
    limited,
    incomplete,
    totalElements: lastPage?.totalElements ?? null,
    loadMore() {
      if (status === 'success' && lastPage?.hasNext && !limited) {
        setRequest({ page: lastPage.page + 1 });
      }
    },
    retry() {
      if (status === 'error') setRequest({ page: request.page });
    },
  };
}

export type FilterOptions = ReturnType<typeof useFilterOptions<FilterOption>>;
