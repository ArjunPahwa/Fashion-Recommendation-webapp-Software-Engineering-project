import ProductImage from './ProductImage.jsx';
import Interactions from './Interactions.jsx';

/**
 * One product, as every list in the application draws it. The picture opens
 * the product's own page where the caller allows it, which records a view;
 * onboarding does not, so that a pick cannot turn into a detour.
 */
export default function ProductCard({ product, activity, rank, detail, wishlist = true }) {
  return (
    <article className="card">
      {rank !== undefined && <p className="rank">#{rank}</p>}
      {activity.open
        ? (
          <button
            type="button"
            className="open"
            aria-label={`Details of ${product.name}`}
            onClick={() => activity.open(product)}
          >
            <ProductImage productId={product.id} name={product.name} />
          </button>
        )
        : <ProductImage productId={product.id} name={product.name} />}
      <h3>{product.name}</h3>
      <p className="meta">{product.productGroup} · {product.colourGroup}</p>
      {detail && <p className="rank">{detail}</p>}
      <Interactions product={product} activity={activity} wishlist={wishlist} />
    </article>
  );
}
