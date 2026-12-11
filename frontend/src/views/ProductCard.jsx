import { useState } from 'react';
import ProductImage from './ProductImage.jsx';

/**
 * One product, as Catalogue, Recommendations and Wishlist all draw it, with
 * the two interactions a customer can make from here.
 *
 * Like is drawn as done once done, never as a toggle: the API has no way to
 * take a like back, and a control that offered to would be lying. Wishlist is
 * a toggle, because the API has both halves.
 */
export default function ProductCard({ product, activity, rank, detail }) {
  const [busy, setBusy] = useState(false);
  const [refused, setRefused] = useState(false);

  const liked = activity.liked.has(product.id);
  const known = activity.wishlist !== null;
  const wishlisted = known && activity.wishlist.some((item) => item.id === product.id);

  async function attempt(action) {
    setBusy(true);
    setRefused(false);
    try {
      await action();
    } catch {
      setRefused(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <article className="card">
      {rank !== undefined && <p className="rank">#{rank}</p>}
      <ProductImage productId={product.id} name={product.name} />
      <h3>{product.name}</h3>
      <p className="meta">{product.productGroup} · {product.colourGroup}</p>
      {detail && <p className="rank">{detail}</p>}
      <div className="actions">
        <button
          type="button"
          className="plain"
          disabled={busy || liked}
          onClick={() => attempt(() => activity.like(product))}
        >
          {liked ? 'Liked' : 'Like'}
        </button>
        <button
          type="button"
          className="plain"
          aria-pressed={wishlisted ? 'true' : 'false'}
          disabled={busy || !known}
          onClick={() => attempt(() => activity.toggleWishlist(product))}
        >
          {wishlisted ? 'Remove from wishlist' : 'Add to wishlist'}
        </button>
      </div>
      {refused && <p role="alert" className="refused">That could not be saved.</p>}
    </article>
  );
}
