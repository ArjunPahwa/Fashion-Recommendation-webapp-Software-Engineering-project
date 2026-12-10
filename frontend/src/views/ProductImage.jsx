import { useEffect, useState } from 'react';
import { token } from '../session.js';

/**
 * A product photograph.
 *
 * This component exists because an <img src> sends no Authorization header,
 * and /api/** is authenticated. A plain tag would make every photograph a 401
 * drawn as a broken image. So the bytes are fetched with the token and handed
 * to the tag as a blob URL.
 *
 * It does not go through api.js, deliberately: that client reads every body as
 * text and parses it as JSON, which is right for the rest of the API and wrong
 * for a JPEG.
 */
export default function ProductImage({ productId, name }) {
  const [source, setSource] = useState(null);
  const [missing, setMissing] = useState(false);

  useEffect(() => {
    let live = true;
    let created = null;

    (async () => {
      try {
        const response = await fetch(`/api/products/${productId}/image`, {
          headers: { Authorization: `Bearer ${token()}` },
        });
        if (!response.ok) {
          if (live) setMissing(true);
          return;
        }
        created = URL.createObjectURL(await response.blob());
        if (live) {
          setSource(created);
        } else {
          // Unmounted while the bytes were in flight. Nothing will ever
          // release this one but here.
          URL.revokeObjectURL(created);
          created = null;
        }
      } catch {
        if (live) setMissing(true);
      }
    })();

    return () => {
      live = false;
      if (created) {
        URL.revokeObjectURL(created);
      }
    };
  }, [productId]);

  // Part of the catalogue has no photograph. That is an ordinary outcome, so
  // it gets a deliberate placeholder rather than a broken-image icon.
  if (missing) {
    return <div className="thumb empty" data-testid="image-placeholder">No photograph</div>;
  }
  if (source === null) {
    return <div className="thumb loading" />;
  }
  return <img className="thumb" src={source} alt={name} />;
}
