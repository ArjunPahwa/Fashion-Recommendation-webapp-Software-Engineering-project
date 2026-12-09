import { useState } from 'react';
import SignIn from './views/SignIn.jsx';
import Catalogue from './views/Catalogue.jsx';
import Recommendations from './views/Recommendations.jsx';
import Policies from './views/Policies.jsx';
import { isAdmin, isSignedIn, role, signOut } from './session.js';

// No router. Three views switched by state is enough for three views, and it
// keeps a dependency out of a frontend whose whole job is to demonstrate the
// backend.
const VIEWS = {
  recommendations: { label: 'Recommendations', Component: Recommendations, adminOnly: false },
  catalogue: { label: 'Catalogue', Component: Catalogue, adminOnly: false },
  policies: { label: 'Policies', Component: Policies, adminOnly: true },
};

export default function App() {
  const [signedIn, setSignedIn] = useState(isSignedIn());
  const [view, setView] = useState('recommendations');

  if (!signedIn) {
    return (
      <main className="shell">
        <SignIn onSignedIn={() => { setView('recommendations'); setSignedIn(true); }} />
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
            onClick={() => setView(key)}
          >
            {definition.label}
          </button>
        ))}
      </nav>

      <Component />
    </main>
  );
}
