import ProductImage from './ProductImage.jsx';
import { useEffect, useState } from 'react';
import { products } from '../api.js';

export default function Catalogue() {
  const [page, setPage] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    products({ page: 0, size: 24 })
      .then((result) => { if (live) setPage(result); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, []);

  if (failed) {
    return <p role="alert">The catalogue could not be loaded.</p>;
  }
  if (page === null) {
    return <p>Loading the catalogue…</p>;
  }

  const items = page.content ?? [];

  // An empty grid and a failed request look identical on screen. Saying which
  // one this is costs a line and saves a demonstration.
  if (items.length === 0) {
    return <p role="status">No products in the catalogue. Run the import first.</p>;
  }

  return (
    <>
      <p className="rank">{page.totalElements} products</p>
      <div className="grid">
        {items.map((item) => (
          <article className="card" key={item.id}>
            <ProductImage productId={item.id} name={item.name} />
            <h3>{item.name}</h3>
            <p className="meta">{item.productGroup} · {item.colourGroup}</p>
            <p className="rank">{item.purchaseCount} purchases</p>
          </article>
        ))}
      </div>
    </>
  );
}
