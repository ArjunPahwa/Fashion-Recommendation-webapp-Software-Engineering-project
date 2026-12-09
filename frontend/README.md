# Frontend

React, three views, its own sign-in against the JWT and RBAC from
increment 2. Specified in `docs/process/delivery-plan.md` section 9.

## Running it

The Spring Boot application must be running on 8080 first.

```
npm install
npm run dev
```

The dev server listens on 5173 and proxies `/api` to 8080, so the browser
only ever talks to one origin. Without the proxy the frontend would need CORS
enabled in `SecurityConfiguration`, which means relaxing a security setting
to work around a development-only inconvenience.

## Tests

```
npm test
```

Vitest and Testing Library, with `jsdom`. `fetch` is stubbed per test; no test
starts the backend, so the suite runs without a database.

CLAUDE.md section 4 applies here as it does to the Java: the failing test is
written and watched to fail before the component exists.

## What is not here

No router. Three views are switched with state, which is enough for them and
avoids a dependency. No component library and no CSS framework: one hand-written
stylesheet.

The token lives in `sessionStorage`. It survives a page refresh and is cleared
when the tab closes. Any script on the page can read it, so this does not
protect the token against an XSS hole — a real deployment would use an
HttpOnly cookie. Stated as a limitation rather than implied to be a design.
