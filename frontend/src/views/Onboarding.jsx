import { useEffect, useState } from 'react';
import { onboardingProducts } from '../api.js';
import ProductCard from './ProductCard.jsx';

/**
 * Shown once, straight after registration (the author's decision). The
 * products are one per product group, chosen by the backend so that new
 * profiles do not all start in the same place. Each pick is a LIKE, the same
 * interaction the cards make. One pick is enough to leave cold start.
 */
export default function Onboarding({ activity, onDone }) {
  const [items, setItems] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    onboardingProducts()
      .then((result) => { if (live) setItems(result ?? []); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, []);

  const picked = items !== null && items.some((item) => activity.liked.has(item.id));
  // No product page from here: a pick should not become a detour.
  const picking = { ...activity, open: undefined };

  return (
    <section>
      <h2>Pick what you like the look of</h2>
      <p className="meta">
        Each pick is recorded as a like, and your recommendations start from them.
      </p>
      {failed && <p role="alert">The products to pick from could not be loaded.</p>}
      {!failed && items === null && <p>Loading…</p>}
      {items !== null && (
        <div className="grid">
          {items.map((item) => (
            <ProductCard key={item.id} product={item} activity={picking} wishlist={false} />
          ))}
        </div>
      )}
      <p>
        <button className="primary" type="button" onClick={onDone}>
          {picked ? 'Continue to recommendations' : 'Skip'}
        </button>
      </p>
    </section>
  );
}
