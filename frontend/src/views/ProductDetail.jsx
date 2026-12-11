import { useEffect, useState } from 'react';
import { product as fetchProduct } from '../api.js';
import ProductImage from './ProductImage.jsx';
import Interactions from './Interactions.jsx';

/**
 * One product's page. The VIEW is recorded by whoever opened it, at the
 * moment of opening, not here: an effect would run twice under StrictMode
 * and record two views for one open.
 */
export default function ProductDetail({ productId, activity, onBack }) {
  const [item, setItem] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    fetchProduct(productId)
      .then((result) => { if (live) setItem(result); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, [productId]);

  return (
    <section className="detail">
      <button type="button" className="plain" onClick={onBack}>Back</button>
      {failed && <p role="alert">This product could not be loaded.</p>}
      {!failed && item === null && <p>Loading the product…</p>}
      {item !== null && (
        <div className="detail-body">
          <ProductImage productId={item.id} name={item.name} />
          <div>
            <h2>{item.name}</h2>
            <dl>
              <dt>Type</dt><dd>{item.productType}</dd>
              <dt>Group</dt><dd>{item.productGroup}</dd>
              <dt>Colour</dt><dd>{item.colourGroup}</dd>
              <dt>Department</dt><dd>{item.department}</dd>
              <dt>Purchases</dt><dd>{item.purchaseCount}</dd>
              <dt>Available</dt><dd>{item.available ? 'Yes' : 'No'}</dd>
            </dl>
            <Interactions product={item} activity={activity} />
          </div>
        </div>
      )}
    </section>
  );
}
