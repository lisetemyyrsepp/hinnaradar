import { useId, useRef } from 'react';
import { getProductPriceComparison } from '../api/catalogue';
import type { ObservedRetailerPrice, ProductPriceComparison, RetailerPriceOffer } from '../api/types';
import { formatProductQuantity, safeProductImageUrl } from '../discovery/productPresentation';
import {
  availabilityLabels, exclusionLabels, formatFreshnessWindow, formatMoney,
  formatObservedAmount, formatPriceTime, formatUnitPrice, freshnessLabels, hasIdentityExclusion,
  isLowestEligibleOffer,
} from './pricePresentation';
import { useProductResource } from './useProductResource';

function PriceTime({ value }: { value: string | null }) {
  const formatted = formatPriceTime(value);
  return formatted === null || value === null
    ? <>Teadmata</> : <time dateTime={value}>{formatted}</time>;
}

function ObservedContext({ price }: { price: ObservedRetailerPrice }) {
  const regular = formatObservedAmount(price.regularPrice, price.currency, price.priceBasis);
  const loyalty = formatObservedAmount(price.loyaltyPrice, price.currency, price.priceBasis);
  const unit = formatUnitPrice(price.unitPrice, price.currency, price.unitPriceUnit);
  const deposit = formatMoney(price.depositAmount, price.currency);
  const quantity = formatProductQuantity(price.quantity, price.quantityUnit);
  return (
    <>
      <dl className="offer-attributes">
        <div><dt>Salvestatud saadavus</dt><dd>{availabilityLabels[price.availability]}</dd></div>
        <div><dt>Ühikuhind</dt><dd>{unit ?? 'Teadmata'}</dd></div>
        <div><dt>Salvestatud kogus</dt><dd>{quantity ?? 'Teadmata'}</dd></div>
        <div><dt>Salvestatud pakke</dt><dd>{price.packCount ?? 'Teadmata'}</dd></div>
        <div><dt>Tavahind</dt><dd>{regular ?? 'Teadmata'}</dd></div>
        <div><dt>Kliendihind</dt><dd>{loyalty ?? 'Teadmata'}</dd></div>
        <div><dt>Pant</dt><dd>{deposit ?? 'Teadmata'}</dd></div>
      </dl>
      {price.promotionDescription?.trim() && (
        <div className="offer-promotion"><strong>Kampaania kirjeldus</strong><p>{price.promotionDescription}</p></div>
      )}
      {(price.promotionStartAt !== null || price.promotionEndAt !== null) && (
        <dl className="offer-attributes">
          <div><dt>Kampaania algus (salvestatud)</dt><dd><PriceTime value={price.promotionStartAt} /></dd></div>
          <div><dt>Kampaania lõpp (salvestatud)</dt><dd><PriceTime value={price.promotionEndAt} /></dd></div>
        </dl>
      )}
    </>
  );
}

function RetailerOffer({ offer, comparison }: { offer: RetailerPriceOffer; comparison: ProductPriceComparison }) {
  const headingId = useId();
  const price = offer.observedPrice;
  const lowest = isLowestEligibleOffer(offer, comparison.lowestComparableSellingPrice);
  const amount = offer.comparable
    ? formatMoney(offer.comparableSellingPrice, comparison.currency)
    : price === null ? null : formatObservedAmount(price.sellingPrice, price.currency, price.priceBasis);
  // Reuse the conservative absolute HTTPS check; never fetch the link.
  // Don't link to a potentially different product on identity exclusions.
  const link = hasIdentityExclusion(offer) ? null : safeProductImageUrl(offer.productUrl);
  return (
    <li className={'retailer-offer' + (lowest ? ' retailer-offer-lowest' : '')}>
      <article aria-labelledby={headingId} className="offer-content">
        <div className="offer-top">
          <div>
            <h3 id={headingId}>{offer.retailer.name}</h3>
            <div className="offer-badges">
              {lowest && <span className="offer-badge offer-badge-lowest">Madalaim võrreldav hind</span>}
              {!offer.comparable && <span className="offer-badge offer-badge-excluded">Ei ole võrreldav</span>}
              <span className={'offer-badge offer-freshness-' + offer.freshness.toLowerCase()}>
                {freshnessLabels[offer.freshness]}
              </span>
              {price?.partialCoverage && <span className="offer-badge">Osaline andmekattuvus</span>}
            </div>
          </div>
          <div className={'offer-amount' + (!offer.comparable ? ' offer-amount-context' : '')}>
            <span className="offer-amount-label">{offer.comparable ? 'Pakendihind' : 'Viimati salvestatud müügihind'}</span>
            <strong>{amount ?? 'Teadmata'}</strong>
          </div>
        </div>
        {!offer.comparable && (
          <div className="offer-reasons">
            <h4>Võrdlusest väljas</h4>
            <ul>{offer.reasons.map(reason => <li key={reason}>{exclusionLabels[reason]}</li>)}</ul>
          </div>
        )}
        {price && <ObservedContext price={price} />}
        <dl className="offer-times">
          {price && (
            <>
              <div><dt>Vaatluse aeg</dt><dd><PriceTime value={offer.observedAt} /></dd></div>
              <div><dt>Viimati kontrollitud</dt><dd><PriceTime value={offer.lastVerifiedAt} /></dd></div>
            </>
          )}
          <div><dt>Viimati nähtud</dt><dd><PriceTime value={offer.listingLastSeenAt} /></dd></div>
        </dl>
        {link && <a className="offer-store-link" href={link} target="_blank" rel="noopener noreferrer"
          aria-label={'Vaata poes ' + offer.retailer.name + ' (avaneb uuel vahelehel)'}>
          Vaata poes <span className="offer-new-tab">(avaneb uuel vahelehel)</span>
        </a>}
      </article>
    </li>
  );
}

function ComparisonResults({ comparison }: { comparison: ProductPriceComparison }) {
  const lowest = formatMoney(comparison.lowestComparableSellingPrice, comparison.currency);
  const tieCount = comparison.offers.filter(offer =>
    isLowestEligibleOffer(offer, comparison.lowestComparableSellingPrice)).length;
  return (
    <>
      <div className={'comparison-summary' + (lowest === null ? ' comparison-summary-empty' : '')}>
        <div>
          <p className="comparison-summary-label">Madalaim võrreldav hind</p>
          <p className="comparison-minimum">{lowest ?? 'Võrreldavat hinda ei leitud'}</p>
          <p className="comparison-count">{comparison.comparableOfferCount} / {comparison.totalListings} pakkumist võrreldavad</p>
          {tieCount > 1 && <p className="comparison-tie">Madalaim hind on sama {tieCount} pakkumisel.</p>}
        </div>
        <dl className="comparison-summary-time">
          <div><dt>Võrdluse aeg</dt><dd><PriceTime value={comparison.asOf} /></dd></div>
          <div><dt>Värskuse piir</dt><dd>{formatFreshnessWindow(comparison.maxAgeSeconds)}</dd></div>
        </dl>
      </div>
      <p className="comparison-disclaimer">
        Võrdlus põhineb salvestatud ja sobitatud poepakkumistel, mitte reaalajas hindadel.
        Võrreldav hind on pakendi müügihind ilma pandi, tarne ja kinnitamata soodustusteta.
        Saadavus võib muutuda. Ajad on Eesti aja järgi.
      </p>
      {comparison.totalListings === 0 ? (
        <p className="notice">Sobitatud poepakkumisi ei leitud.</p>
      ) : (
        <ul className="retailer-offer-list" role="list" aria-label="Poodide pakkumised">
          {comparison.offers.map(offer => <RetailerOffer key={offer.listingId} offer={offer} comparison={comparison} />)}
        </ul>
      )}
    </>
  );
}

export function PriceComparisonSection({ productId }: { productId: number }) {
  const { state, retry } = useProductResource(productId, getProductPriceComparison);
  const headingId = useId();
  const region = useRef<HTMLElement>(null);

  function reload() {
    region.current?.focus();
    retry();
  }

  const announcement = state.status === 'loading' ? 'Hindade laadimine…'
    : state.status === 'success'
      ? 'Hinnavõrdlus laaditud. ' + state.data.comparableOfferCount + ' / ' +
        state.data.totalListings + ' pakkumist võrreldavad.'
      : '';

  return (
    <section id="price-comparison" className="price-comparison" aria-labelledby={headingId} ref={region}
      tabIndex={-1} aria-busy={state.status === 'loading'}>
      <div className="comparison-heading">
        <h2 id={headingId}>Hinnavõrdlus</h2>
        {state.status === 'success' && <button type="button" className="secondary-button" onClick={reload}>Värskenda võrdlust</button>}
      </div>
      <p className={state.status === 'loading' ? 'notice' : 'sr-only'} role="status"
        aria-live="polite" aria-atomic="true">{announcement}</p>
      {state.status === 'error' && (
        <div className="notice error-notice">
          <p role="alert">{state.httpStatus === 409 && state.code === 'COMPARISON_TOO_LARGE'
            ? 'Pakkumisi on täieliku võrdluse jaoks liiga palju.'
            : state.httpStatus === 404
              ? 'Selle toote hinnavõrdlus ei ole enam saadaval.'
              : 'Hindade laadimine ebaõnnestus.'}</p>
          <button type="button" className="secondary-button" onClick={reload}>Proovi hindu uuesti</button>
        </div>
      )}
      {state.status === 'success' && <ComparisonResults comparison={state.data} />}
    </section>
  );
}
