import { DEFAULT_PAGE_SIZE, MAX_PAGE_OFFSET, MAX_QUERY_LENGTH } from '../api/catalogue';
import type { ProductSearchParams } from '../api/types';

export interface SearchDraft {
  q: string;
  brandId: string;
  categoryId: string;
}

export type SearchRequest = ProductSearchParams & { page: number; size: number };

export function emptyDraft(): SearchDraft {
  return { q: '', brandId: '', categoryId: '' };
}

export function initialSearch(): SearchRequest {
  return { page: 0, size: DEFAULT_PAGE_SIZE };
}

export function validateDraft(draft: SearchDraft): string | null {
  if ([...draft.q].length > MAX_QUERY_LENGTH) {
    return 'Otsing võib sisaldada kuni 200 tähemärki.';
  }
  if (/[\p{Cc}\p{Cf}\p{Cs}]/u.test(draft.q)) {
    return 'Otsing sisaldab lubamatuid tähemärke.';
  }
  for (const id of [draft.brandId, draft.categoryId]) {
    if (id !== '' && (!/^[0-9]+$/.test(id) || !Number.isSafeInteger(Number(id)) || Number(id) <= 0)) {
      return 'Vali kehtiv bränd ja kategooria.';
    }
  }
  return null;
}

/** Submit from the first page; preserve literal text for backend normalization. */
export function appliedSearch(draft: SearchDraft): SearchRequest {
  return {
    ...initialSearch(),
    q: draft.q === '' ? undefined : draft.q,
    brandId: draft.brandId === '' ? undefined : Number(draft.brandId),
    categoryId: draft.categoryId === '' ? undefined : Number(draft.categoryId),
  };
}

export function canRequestPage(page: number, size: number): boolean {
  return Number.isSafeInteger(page) && page >= 0 &&
    Number.isSafeInteger(size) && size > 0 && page <= Math.floor(MAX_PAGE_OFFSET / size);
}
