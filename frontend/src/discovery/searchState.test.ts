import { describe, expect, it } from 'vitest';
import { appliedSearch, canRequestPage, emptyDraft, initialSearch, validateDraft } from './searchState';

describe('product discovery search state', () => {
  it('starts on the first page with no filters', () => {
    expect(emptyDraft()).toEqual({ q: '', brandId: '', categoryId: '' });
    expect(initialSearch()).toEqual({ page: 0, size: 20 });
  });

  it('applies all filters together and retains the original literal query', () => {
    expect(appliedSearch({ q: '  õun %_!  ', brandId: '4', categoryId: '7' }))
      .toEqual({ q: '  õun %_!  ', brandId: 4, categoryId: 7, page: 0, size: 20 });
  });

  it('omits empty filter fields rather than sending zero IDs', () => {
    expect(appliedSearch(emptyDraft())).toEqual({
      q: undefined, brandId: undefined, categoryId: undefined, page: 0, size: 20,
    });
  });

  it('accepts 200 Unicode code points and rejects 201', () => {
    expect(validateDraft({ ...emptyDraft(), q: '🍎'.repeat(200) })).toBeNull();
    expect(validateDraft({ ...emptyDraft(), q: '🍎'.repeat(201) })).not.toBeNull();
  });

  it.each(['\u0000', '\u001f', '\u200b', '\ud800'])('rejects unsupported query characters', q => {
    expect(validateDraft({ ...emptyDraft(), q })).not.toBeNull();
  });

  it.each(['0', '-1', '1e2', '1.2', '9007199254740992'])('rejects invalid IDs: %s', id => {
    expect(validateDraft({ ...emptyDraft(), brandId: id })).not.toBeNull();
    expect(validateDraft({ ...emptyDraft(), categoryId: id })).not.toBeNull();
  });

  it('validates pagination at the backend offset boundary', () => {
    expect(canRequestPage(5000, 20)).toBe(true);
    expect(canRequestPage(5001, 20)).toBe(false);
    expect(canRequestPage(-1, 20)).toBe(false);
    expect(canRequestPage(1.5, 20)).toBe(false);
    expect(canRequestPage(1, 0)).toBe(false);
  });
});
