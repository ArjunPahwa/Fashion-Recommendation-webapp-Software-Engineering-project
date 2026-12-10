import ProductImage from './ProductImage.jsx';
import { useEffect, useState } from 'react';
import { recommendations } from '../api.js';
import { isAdmin } from '../session.js';

export default function Recommendations() {
  const [result, setResult] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let live = true;
    recommendations({ limit: 20 })
      .then((response) => { if (live) setResult(response); })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, []);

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
              <article className="card" key={item.id}>
                <p className="rank">#{index + 1}</p>
                <ProductImage productId={item.id} name={item.name} />
                <h3>{item.name}</h3>
                <p className="meta">{item.productGroup} · {item.colourGroup}</p>
              </article>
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
