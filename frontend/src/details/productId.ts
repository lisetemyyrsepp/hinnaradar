/** Canonical product IDs use decimal digits and must round-trip through JS safely. */
export function parseProductId(value: string | undefined): number | null {
  if (value === undefined || value.length === 0 || /[^0-9]/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) && id > 0 ? id : null;
}
