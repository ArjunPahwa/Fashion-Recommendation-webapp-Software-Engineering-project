import ProductCard from './ProductCard.jsx';

/**
 * The wishlist App fetched once at sign-in, and has kept current since. No
 * request of its own: a second copy of the list could disagree with the
 * buttons on every other card.
 */
export default function Wishlist({ activity }) {
  if (activity.wishlistFailed) {
    return <p role="alert">The wishlist could not be loaded.</p>;
  }
  if (activity.wishlist === null) {
    return <p>Loading your wishlist…</p>;
  }
  if (activity.wishlist.length === 0) {
    return <p role="status">Your wishlist is empty.</p>;
  }
  return (
    <div className="grid">
      {activity.wishlist.map((item) => (
        <ProductCard key={item.id} product={item} activity={activity} />
      ))}
    </div>
  );
}
