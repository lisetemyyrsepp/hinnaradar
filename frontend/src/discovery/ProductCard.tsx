import { useId, useState } from 'react';
import type { ProductSummary } from '../api/types';
import { formatProductQuantity, safeProductImageUrl } from './productPresentation';

function ProductImage({ url }: { url: string | null }) {
  const [failed, setFailed] = useState(false);
  return (
    <div className="product-card-media">
      {url !== null && !failed ? (
        <img
          src={url}
          alt=""
          loading="lazy"
          decoding="async"
          referrerPolicy="no-referrer"
          onError={() => setFailed(true)}
        />
      ) : (
        <div className="product-image-placeholder">
          <span>Pilt puudub</span>
        </div>
      )}
    </div>
  );
}

export function ProductCard({ product }: { product: ProductSummary }) {
  const nameId = useId();
  const url = safeProductImageUrl(product.imageUrl);
  const quantity = formatProductQuantity(product.quantity, product.quantityUnit);

  return (
    <li className="product-card">
      <article className="product-card-content" aria-labelledby={nameId}>
        <ProductImage key={url ?? 'no-image'} url={url} />
        <div className="product-card-body">
          {product.brand && <p className="product-card-brand">{product.brand.name}</p>}
          <h3 id={nameId} className="product-card-name">{product.name}</h3>
          {product.category && <p className="product-card-category">{product.category.name}</p>}
          <div className="product-card-attributes">
            <p className="product-card-quantity">{quantity === null ? 'Kogus teadmata' : 'Kogus: ' + quantity}</p>
            {product.packCount > 1 && <p className="product-card-detail">Pakke: {product.packCount}</p>}
            {product.variableWeight && <p className="product-card-detail">Muutuv kaal</p>}
          </div>
        </div>
      </article>
    </li>
  );
}
