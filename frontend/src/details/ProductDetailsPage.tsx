import { useEffect, useRef } from 'react';
import { Link, useParams } from 'react-router';
import { getProductDetails } from '../api/catalogue';
import type { ProductDetails } from '../api/types';
import { ProductImage } from '../discovery/ProductImage';
import { formatProductQuantity, safeProductImageUrl } from '../discovery/productPresentation';
import { parseProductId } from './productId';
import { useProductResource } from './useProductResource';
import { PriceComparisonSection } from './PriceComparisonSection';

function ProductInfo({ product }: { product: ProductDetails }) {
  const url = safeProductImageUrl(product.imageUrl);
  const quantity = formatProductQuantity(product.quantity, product.quantityUnit);
  return (
    <div className="product-detail-panel">
      <div className="product-detail-heading">
        <h1 id="product-detail-title">{product.name}</h1>
        <a className="product-jump-link" href="#price-comparison" onClick={event => {
          const target = document.getElementById('price-comparison');
          if (target) {
            event.preventDefault();
            target.focus();
          }
        }}>Hinnavõrdluse juurde <span aria-hidden="true">↓</span></a>
      </div>
      <ProductImage url={url} key={url ?? 'no-image'} />
      <div className="product-detail-info">
        <dl className="product-detail-attributes">
          <div><dt>Bränd</dt><dd>{product.brand?.name ?? 'Teadmata'}</dd></div>
          <div><dt>Kategooria</dt><dd>{product.category?.name ?? 'Teadmata'}</dd></div>
          <div><dt>Kogus</dt><dd>{quantity ?? 'Teadmata'}</dd></div>
          <div><dt>Pakke</dt><dd>{product.packCount}</dd></div>
        </dl>
        {product.variableWeight && <p className="product-weight-note">Muutuv kaal</p>}
        {product.description?.trim() && (
          <section className="product-description" aria-labelledby="product-description-title">
            <h2 id="product-description-title">Kirjeldus</h2>
            <p>{product.description}</p>
          </section>
        )}
      </div>
    </div>
  );
}

function DetailsForId({ id }: { id: number }) {
  const { state, retry } = useProductResource(id, getProductDetails);
  const region = useRef<HTMLElement>(null);
  const product = state.status === 'success' ? state.data : null;

  useEffect(() => {
    const original = document.title;
    document.title = product ? product.name + ' | HinnaRadar' : 'Toote andmed | HinnaRadar';
    return () => { document.title = original; };
  }, [product]);

  function retryDetails() {
    region.current?.focus();
    retry();
  }

  return (
    <section className="product-detail-content" ref={region} tabIndex={-1}
      aria-labelledby="product-detail-title" aria-busy={state.status === 'loading'}>
      {state.status === 'loading' && (
        <>
          <h1 id="product-detail-title">Toote andmed</h1>
          <p className="notice" role="status">Toote andmete laadimine…</p>
        </>
      )}
      {state.status === 'error' && (
        <>
          <h1 id="product-detail-title">{state.httpStatus === 404 ? 'Toodet ei leitud' : 'Toote andmed'}</h1>
          <div className="notice error-notice">
            <p role="alert">{state.httpStatus === 404
              ? 'See toode puudub kataloogist.'
              : 'Toote andmete laadimine ebaõnnestus.'}</p>
            {state.httpStatus !== 404 &&
              <button type="button" className="secondary-button" onClick={retryDetails}>Proovi uuesti</button>}
          </div>
        </>
      )}
      {product && (
        <>
          <ProductInfo product={product} />
          <PriceComparisonSection productId={id} />
        </>
      )}
    </section>
  );
}

export function ProductDetailsPage() {
  const { id } = useParams();
  const productId = parseProductId(id);
  return (
    <div className="product-detail">
      <Link to="/" className="product-back-link"><span aria-hidden="true">←</span> Tagasi toodete juurde</Link>
      {productId === null ? (
        <section aria-labelledby="product-detail-title">
          <h1 id="product-detail-title">Toodet ei leitud</h1>
          <p className="notice" role="alert">Toote aadress ei ole kehtiv.</p>
        </section>
      ) : <DetailsForId key={productId} id={productId} />}
    </div>
  );
}
