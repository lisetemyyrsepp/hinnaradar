import { useState } from 'react';

export function ProductImage({ url }: { url: string | null }) {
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
