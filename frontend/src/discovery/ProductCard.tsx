import { useId } from 'react';
import { Link } from 'react-router';
import { ProductImage } from './ProductImage';
import type { ProductSummary } from '../api/types';
import { formatProductQuantity, safeProductImageUrl } from './productPresentation';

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
          <h3 id={nameId} className="product-card-name">
            <Link to={'/products/' + product.id}>{product.name}</Link>
          </h3>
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
