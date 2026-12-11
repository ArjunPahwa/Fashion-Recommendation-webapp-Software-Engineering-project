import ProductCard from './ProductCard.jsx';
import { useEffect, useState } from 'react';
import { SHOPPING_FOR, products } from '../api.js';

export default function Catalogue({ activity }) {
  const [page, setPage] = useState(null);
  const [failed, setFailed] = useState(false);
  const [indexGroup, setIndexGroup] = useState('');

  useEffect(() => {
    let live = true;
    products({ page: 0, size: 24, indexGroup: indexGroup || null })
      .then((result) => { if (live) setPage(result); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, [indexGroup]);

  if (failed) {
    return <p role="alert">The catalogue could not be loaded.</p>;
  }
  if (page === null) {
    return <p>Loading the catalogue…</p>;
  }

  const items = page.content ?? [];

  const filter = (
    <label className="filter">
      Shopping for
      <select value={indexGroup} onChange={(event) => setIndexGroup(event.target.value)}>
        <option value="">Everything</option>
        {SHOPPING_FOR.map((group) => <option key={group} value={group}>{group}</option>)}
      </select>
    </label>
  );

  // An empty grid and a failed request look identical on screen. Saying which
  // one this is costs a line and saves a demonstration.
  if (items.length === 0) {
    return indexGroup
      ? <>{filter}<p role="status">No products in {indexGroup}.</p></>
      : <p role="status">No products in the catalogue. Run the import first.</p>;
  }

  return (
    <>
      {filter}
      <p className="rank">{page.totalElements} products</p>
      <div className="grid">
        {items.map((item) => (
          <ProductCard
            key={item.id}
            product={item}
            activity={activity}
            detail={`${item.purchaseCount} purchases`}
          />
        ))}
      </div>
    </>
  );
}
