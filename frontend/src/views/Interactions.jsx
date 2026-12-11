import { useState } from 'react';

/**
 * Like and wishlist, wherever a product is shown.
 *
 * Like is drawn as done once done, never as a toggle: the API has no way to
 * take a like back, and a control that offered to would be lying. Wishlist is
 * a toggle, because the API has both halves. Onboarding leaves the wishlist
 * out: there a pick is a like and nothing else.
 */
export default function Interactions({ product, activity, wishlist = true }) {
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
    <>
      <div className="actions">
        <button
          type="button"
          className="plain"
          disabled={busy || liked}
          onClick={() => attempt(() => activity.like(product))}
        >
          {liked ? 'Liked' : 'Like'}
        </button>
        {wishlist && (
          <button
            type="button"
            className="plain"
            aria-pressed={wishlisted ? 'true' : 'false'}
            disabled={busy || !known}
            onClick={() => attempt(() => activity.toggleWishlist(product))}
          >
            {wishlisted ? 'Remove from wishlist' : 'Add to wishlist'}
          </button>
        )}
      </div>
      {refused && <p role="alert" className="refused">That could not be saved.</p>}
    </>
  );
}
