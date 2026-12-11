import ProductCard from './ProductCard.jsx';
import { useCallback, useEffect, useRef, useState } from 'react';
import { recommendations } from '../api.js';
import { isAdmin } from '../session.js';

export default function Recommendations({ activity }) {
  const [result, setResult] = useState(null);
  const [failed, setFailed] = useState(false);
  const [stale, setStale] = useState(false);
  const latest = useRef(0);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    let live = true;
    recommendations({ limit: 20 })
      .then((response) => { if (live) setResult(response); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; mounted.current = false; };
  }, []);

  // The author's decision (increment 9): after a like or a wishlist change
  // here, fetch the list again. The backend rebuilds the profile in the same
  // transaction as the interaction, so the next request already reflects
  // it. The current list stays on screen until the new one arrives, and a
  // failed update keeps it rather than blanking the page. Only the newest
  // request may land, so two quick clicks cannot leave an older list showing.
  const refresh = useCallback(() => {
    const request = ++latest.current;
    recommendations({ limit: 20 })
      .then((response) => {
        if (!mounted.current || request !== latest.current) return;
        setResult(response);
        setStale(false);
      })
      .catch(() => {
        if (mounted.current && request === latest.current) setStale(true);
      });
  }, []);

  // Not awaited: the card's button is free again as soon as the action is
  // saved, not when the new list arrives.
  const updating = {
    ...activity,
    async like(product) {
      await activity.like(product);
      refresh();
    },
    async toggleWishlist(product) {
      await activity.toggleWishlist(product);
      refresh();
    },
  };

  if (failed) {
    return <p role="alert">Recommendations could not be loaded.</p>;
  }
  if (result === null) {
    return <p>Working out your recommendations…</p>;
  }

  const items = result.products ?? [];

  return (
    <>
      {/*
        orchestrator.md section 5.2: silent degradation is a defect. A new
        account has no profile and no BPR row, so popularity carries the
        request alone — a correct outcome of a working system, which the view
        says out loud rather than presenting as a full result.
      */}
      {stale && (
        <p role="status">Your recommendations could not be updated. Showing the last list.</p>
      )}

      {result.degraded && (
        <p role="status">
          Showing a reduced set
          {result.sourcesEmpty?.length > 0
            && `: ${result.sourcesEmpty.join(' and ')} returned nothing`}
          {result.reason && ` (${result.reason})`}.
        </p>
      )}

      {items.length === 0
        ? <p>Nothing to recommend yet.</p>
        : (
          <div className="grid">
            {items.map((item, index) => (
              <ProductCard key={item.id} product={item} activity={updating} rank={index + 1} />
            ))}
          </div>
        )}

      {/*
        Attribution names the policies behind the ordering, which is the
        administrator's merchandising strategy. The endpoint omits it for a
        customer; this check means the view does not depend on that for its
        correctness, but neither does it invent a second rule — if the field
        is absent there is nothing to show.
      */}
      {isAdmin() && result.applications && (
        <section className="attribution" data-testid="attribution">
          <h2>Policies that shaped this order</h2>
          {result.applications.length === 0
            ? <p className="meta">No policy affected this result.</p>
            : (
              <ul>
                {result.applications.map((application, index) => (
                  <li key={`${application.policyId}-${application.productId}-${index}`}>
                    <code>{application.policyId}</code> {application.effect.toLowerCase()}
                    {' '}<code>{application.productId}</code>
                    {application.value !== null && application.value !== undefined
                      && ` by ${application.value}`}
                  </li>
                ))}
              </ul>
            )}
        </section>
      )}
    </>
  );
}
