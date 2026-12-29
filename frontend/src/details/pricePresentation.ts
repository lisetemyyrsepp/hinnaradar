import type {
  AvailabilityStatus, PriceBasis, PriceExclusionReason, PriceFreshness, QuantityUnit, RetailerPriceOffer,
} from '../api/types';

const amountFormat = new Intl.NumberFormat('et-EE', {
  minimumFractionDigits: 2, maximumFractionDigits: 4,
});
const timeFormat = new Intl.DateTimeFormat('et-EE', {
  timeZone: 'Europe/Tallinn',
  year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
});
const unitLabels: Record<QuantityUnit, string> = { KG: 'kg', L: 'l', PCS: 'tk' };

export const freshnessLabels: Record<PriceFreshness, string> = {
  FRESH: 'Hiljuti kontrollitud',
  STALE: 'Aegunud',
  UNKNOWN: 'Värskus teadmata',
};

export const availabilityLabels: Record<AvailabilityStatus, string> = {
  IN_STOCK: 'Laos',
  OUT_OF_STOCK: 'Laost otsas',
  UNAVAILABLE: 'Pole saadaval',
  UNKNOWN: 'Teadmata',
};

export const exclusionLabels: Record<PriceExclusionReason, string> = {
  NO_OBSERVATION: 'Hinnavaatlus puudub.',
  IDENTITY_UNCONFIRMED: 'Toote varasem vastavus on kinnitamata.',
  IDENTITY_MISMATCH: 'Varasem vaatlus kuulub teisele tootele.',
  VARIABLE_WEIGHT: 'Muutuva kaaluga toode.',
  PACKAGE_CONTEXT_UNKNOWN: 'Pakendi andmed on puudulikud.',
  PACKAGE_CONTEXT_MISMATCH: 'Pakendi andmed ei ühti.',
  UNSUPPORTED_PRICE_BASIS: 'Hind ei ole võrreldav pakendihind.',
  UNSUPPORTED_CURRENCY: 'Valuuta ei sobi eurohindade võrdluseks.',
  MISSING_SELLING_PRICE: 'Müügihind puudub.',
  INVALID_SELLING_PRICE: 'Müügihind ei ole kehtiv.',
  UNAVAILABLE: 'Toode ei olnud vaatluse ajal saadaval.',
  AVAILABILITY_UNKNOWN: 'Saadavus on kinnitamata.',
  INVALID_TIMESTAMPS: 'Hinna ajad on puudulikud või vastuolulised.',
  STALE: 'Hinna viimasest kontrollist on möödunud liiga palju aega.',
  LATER_SEEN_WITHOUT_PRICE_VERIFICATION: 'Toodet nähti hiljem ilma hinda kinnitamata.',
  VERIFICATION_RUN_NOT_SUCCESSFUL: 'Viimane hinna kontroll ei õnnestunud.',
  PROMOTION_TERMS_UNCONFIRMED: 'Kampaania tingimused on kinnitamata.',
};

/** No arithmetic, currency conversion or rounding below stored precision. */
export function formatMoney(amount: number | null, currency: string | null): string | null {
  if (amount === null || !Number.isFinite(amount) || amount < 0 ||
      !currency || currency.length !== 3 || !/^[A-Z]{3}$/.test(currency)) return null;
  return amountFormat.format(amount) + '\u00a0' + (currency === 'EUR' ? '€' : currency);
}

export function formatObservedAmount(amount: number | null, currency: string, basis: PriceBasis): string | null {
  const money = formatMoney(amount, currency);
  if (money === null) return null;
  if (basis === 'PACKAGE') return money;
  if (basis === 'UNKNOWN') return money + ' (hinna alus teadmata)';
  return money + ' / ' + unitLabels[basis];
}

export function formatUnitPrice(amount: number | null, currency: string, unit: QuantityUnit | null): string | null {
  const money = formatMoney(amount, currency);
  return money === null || unit === null ? null : money + ' / ' + unitLabels[unit];
}

export function formatPriceTime(value: string | null): string | null {
  if (value === null) return null;
  const time = Date.parse(value);
  return Number.isFinite(time) ? timeFormat.format(time) : null;
}

export function formatFreshnessWindow(seconds: number): string {
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  return [hours > 0 ? hours + ' h' : '', minutes > 0 ? minutes + ' min' : '']
    .filter(Boolean).join(' ');
}

/** Highlight every server-eligible listing that equals the server's exact minimum. */
export function isLowestEligibleOffer(offer: RetailerPriceOffer, lowest: number | null): boolean {
  return offer.comparable && lowest !== null && offer.comparableSellingPrice !== null &&
    offer.comparableSellingPrice === lowest;
}

export function hasIdentityExclusion(offer: RetailerPriceOffer): boolean {
  return offer.reasons.some(reason => reason === 'IDENTITY_MISMATCH' || reason === 'IDENTITY_UNCONFIRMED');
}
