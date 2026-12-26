import type { QuantityUnit } from '../api/types';

const quantityFormat = new Intl.NumberFormat('et-EE', { maximumFractionDigits: 4 });

/** Format the stored total quantity, never a derived per-pack quantity. */
export function formatProductQuantity(quantity: number | null, unit: QuantityUnit | null): string | null {
  if (quantity === null || unit === null || !Number.isFinite(quantity) || quantity <= 0) {
    return null;
  }

  let amount = quantity;
  let symbol: string;
  switch (unit) {
    case 'KG':
      if (quantity < 1) {
        amount = quantity * 1000;
        symbol = 'g';
      } else {
        symbol = 'kg';
      }
      break;
    case 'L':
      if (quantity < 1) {
        amount = quantity * 1000;
        symbol = 'ml';
      } else {
        symbol = 'l';
      }
      break;
    case 'PCS':
      symbol = 'tk';
      break;
    default:
      return null;
  }
  return quantityFormat.format(amount) + ' ' + symbol;
}

/**
 * Catalogue image metadata is untrusted. Only render absolute HTTPS URLs
 * with a DNS-style host, no credentials and no non-default port.
 * This is a conservative browser-side display policy, not a DNS or rights check.
 */
export function safeProductImageUrl(raw: string | null): string | null {
  if (raw === null) return null;
  const candidate = raw.trim();
  if (!/^https:\/\//i.test(candidate) || /[\s\\\p{Cc}\p{Cf}]/u.test(candidate)) {
    return null;
  }

  try {
    const url = new URL(candidate);
    const host = url.hostname.toLowerCase().replace(/\.$/, '');
    if (url.protocol !== 'https:' || url.username || url.password || url.port ||
        !host.includes('.') || /^\d+(?:\.\d+){3}$/.test(host) ||
        host.includes(':') || /\.(?:localhost|local|internal)$/.test(host)) {
      return null;
    }
    return url.href;
  } catch {
    return null;
  }
}
