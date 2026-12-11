import { useEffect, useState } from 'react';
import SignIn from './views/SignIn.jsx';
import Register from './views/Register.jsx';
import Catalogue from './views/Catalogue.jsx';
import Recommendations from './views/Recommendations.jsx';
import Wishlist from './views/Wishlist.jsx';
import Preferences from './views/Preferences.jsx';
import Policies from './views/Policies.jsx';
import Jobs from './views/Jobs.jsx';
import Onboarding from './views/Onboarding.jsx';
import ProductDetail from './views/ProductDetail.jsx';
import * as api from './api.js';
import { isAdmin, isSignedIn, role, signOut } from './session.js';
import { preference, setPreference } from './theme.js';

// No router. Views switched by state are enough for this many views, and it
// keeps a dependency out of a frontend whose whole job is to demonstrate the
// backend.
const VIEWS = {
  recommendations: { label: 'Recommendations', Component: Recommendations, adminOnly: false },
  catalogue: { label: 'Catalogue', Component: Catalogue, adminOnly: false },
  wishlist: { label: 'Wishlist', Component: Wishlist, adminOnly: false },
  preferences: { label: 'Preferences', Component: Preferences, adminOnly: false },
  policies: { label: 'Policies', Component: Policies, adminOnly: true },
  jobs: { label: 'Jobs', Component: Jobs, adminOnly: true },
};

/**
 * What the signed-in customer has done, held here so that every card in
 * every view agrees.
 *
 * The wishlist is fetched once after sign-in and then kept current by the
 * calls that change it, rather than re-fetched by each view. Likes are known
 * only for this session: the API records a like but has no way to read likes
 * back, so after a reload a liked product offers "Like" again, and a second
 * like is recorded as a second interaction.
 */
function useActivity(signedIn) {
  const [wishlist, setWishlist] = useState(null);
  const [wishlistFailed, setWishlistFailed] = useState(false);
  const [liked, setLiked] = useState(() => new Set());

  useEffect(() => {
    if (!signedIn) {
      setWishlist(null);
      setWishlistFailed(false);
      setLiked(new Set());
      return undefined;
    }
    let live = true;
    api.wishlist()
      .then((products) => { if (live) setWishlist(products ?? []); })
      .catch(() => { if (live) setWishlistFailed(true); });
    return () => { live = false; };
  }, [signedIn]);

  async function like(product) {
    await api.like(product.id);
    setLiked((current) => new Set(current).add(product.id));
  }

  async function toggleWishlist(product) {
    if (wishlist.some((item) => item.id === product.id)) {
      await api.removeFromWishlist(product.id);
      setWishlist((current) => current.filter((item) => item.id !== product.id));
    } else {
      await api.addToWishlist(product.id);
      setWishlist((current) => [product, ...current]);
    }
  }

  return { wishlist, wishlistFailed, liked, like, toggleWishlist };
}

function ThemeChoice() {
  const [choice, setChoice] = useState(preference);
  return (
    <select
      className="theme"
      aria-label="Theme"
      value={choice}
      onChange={(event) => { setPreference(event.target.value); setChoice(event.target.value); }}
    >
      <option value="system">System theme</option>
      <option value="light">Light</option>
      <option value="dark">Dark</option>
    </select>
  );
}

export default function App() {
  const [signedIn, setSignedIn] = useState(isSignedIn());
  const [registering, setRegistering] = useState(false);
  const [view, setView] = useState('recommendations');
  const [onboarding, setOnboarding] = useState(false);
  const [detail, setDetail] = useState(null);
  const base = useActivity(signedIn);

  // Opening a product records a VIEW, every time (the author's decision).
  // Recorded here, at the click, rather than when the page mounts, so that
  // StrictMode's double effect cannot count one open twice. A view that
  // fails to record does not stop the page opening: the product is still
  // worth showing, and the view is the lesser loss.
  const activity = {
    ...base,
    open(product) {
      api.view(product.id).catch(() => {});
      setDetail(product.id);
    },
  };

  if (!signedIn) {
    const enter = (newAccount) => {
      setView('recommendations');
      setDetail(null);
      setRegistering(false);
      setOnboarding(newAccount);
      setSignedIn(true);
    };
    return (
      <main className="shell">
        {registering
          ? <Register onSignedIn={() => enter(true)} onCancel={() => setRegistering(false)} />
          : <SignIn onSignedIn={() => enter(false)} onRegister={() => setRegistering(true)} />}
      </main>
    );
  }

  if (onboarding) {
    return (
      <main className="shell">
        <Onboarding activity={base} onDone={() => setOnboarding(false)} />
      </main>
    );
  }

  const visible = Object.entries(VIEWS)
    .filter(([, definition]) => !definition.adminOnly || isAdmin());
  const { Component } = VIEWS[view];

  return (
    <main className="shell">
      <header className="bar">
        <h1>Fashion Recommender</h1>
        <span className="who">
          Signed in as {role()?.toLowerCase()}
          {' '}
          <ThemeChoice />
          <button
            className="plain"
            type="button"
            onClick={() => { signOut(); setSignedIn(false); }}
          >
            Sign out
          </button>
        </span>
      </header>

      {/*
        The policy tab is hidden from a customer, but /api/admin/** is
        hasRole("ADMIN") in SecurityConfiguration, so hiding it is a courtesy
        and not the control. Hiding it is still right: a visible tab that
        always fails is worse than no tab.
      */}
      <nav className="tabs">
        {visible.map(([key, definition]) => (
          <button
            key={key}
            type="button"
            aria-current={key === view ? 'page' : undefined}
            onClick={() => { setView(key); setDetail(null); }}
          >
            {definition.label}
          </button>
        ))}
      </nav>

      {detail === null
        ? <Component activity={activity} />
        : <ProductDetail productId={detail} activity={activity} onBack={() => setDetail(null)} />}
    </main>
  );
}
