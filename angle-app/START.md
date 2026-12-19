# Start AngleApp (Spring + React)

Every page has been migrated from Thymeleaf to React, including the landing, login,
2FA, sign-up and admin pages. The old Thymeleaf pages are still there as a fallback
(see [Roll back](#roll-back-to-the-old-ui)).

---

## How it fits together

There is **no React server**. React is a JavaScript library that runs **in the browser**.
Spring is the only server:

```
┌──────────────────────────┐            ┌──────────────────────────┐
│  SPRING (port 9010)      │  ───────▶  │  BROWSER                 │
│  - sends the React files │   files    │  runs React, which draws │
│  - login, 2FA, sessions  │            │  the page                │
│  - data at /api/...      │  ◀───────  │  asks for data at /api   │
└──────────────────────────┘    JSON    └──────────────────────────┘
```

- Browsers can't run `.tsx` files, so `npm run build` converts them **once** into plain
  `.js`/`.css` files in `src/main/resources/static/app/`. Spring serves them like any
  other static file. React is still inside that JS; only the format changes.
- **Vite** (port 5173) is a **development-only** tool that does the same conversion live
  on every save. It is not needed to run the app.

### What happens when someone opens `/dashboard`

```
GET /dashboard
  → SecurityConfig          logged in? 2FA done?  (no → login / 2FA page)
  → ReactRedirectConfig     page is in UiProperties.REACT_PAGES → 302 to /app/dashboard
GET /app/dashboard
  → SpaController           returns index.html + the React JS bundle
Browser runs React
  → GET /api/dashboard/summary  (frontend/src/api/client.ts, axios baseURL "/api")
  → DashboardApiController  returns JSON → React fills in the page
```

### Where things live

| Part | File |
|---|---|
| The one place React calls Spring (axios, `/api`) | `frontend/src/api/client.ts` |
| API calls per feature | `frontend/src/api/*.ts` |
| Pages / routes / sidebar | `frontend/src/pages/`, `frontend/src/router.tsx`, `frontend/src/layout/nav.ts` |
| The switch: old URL → React URL | `UiProperties.REACT_PAGES` + `ReactRedirectConfig.java` |
| Serves the React app at `/app/**` | `SpaController.java` |
| Login rules, public pages | `SecurityConfig.java`, `TwoFactorAuthenticationFilter.java` |

### Sign-in pages

The React login, 2FA and sign-up pages only **draw** the forms. The forms still post
to Spring's own handlers (`/auth/login`, `/auth/2fa`, `/auth/signup`, `/logout`), so
lockouts, IP blocking, the audit log, remember-me and 2FA all stay on the server.
React gets the CSRF token for those forms from `GET /auth/session`.

Public without login: `/app/welcome`, `/app/auth/**`, `/app/index.html`, `/app/assets/**`.
Every other `/app/**` page needs login (and 2FA, if the user has it on).

---

## 1. One-time setup

```bash
# Java 17 (Maven's default JDK 27 breaks Lombok, so the build fails)
brew install openjdk@17

# Node.js (only to build React / run the dev tool)
brew install node

# MySQL must be running (database "angleapp" is created automatically)
brew services start mysql

# React dependencies (re-run after pulling when package.json changed)
cd angle-app/frontend
npm install
```

You also need a `.env` file in `angle-app/` with your DB / broker secrets.
Spring reads it automatically. Never commit it.

---

## 2. Run like production (one server, recommended for testing)

```bash
# build React (after every React change: build again, then restart Spring)
cd angle-app/frontend
npm run build          # ends with "✓ built in …s"

# start Spring in React mode — do NOT set UI_REACT_ORIGIN here
cd ..
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
UI_VERSION=react mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

Wait for `Started ... on port 9010`, then open **http://localhost:9010/**.
Everything (pages, JS, login, data) comes from port 9010.

### As a single jar (exactly how a server would run it)

```bash
cd angle-app/frontend && npm run build
cd ..
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
mvn clean package -DskipTests
UI_VERSION=react java -jar target/*.jar --spring.profiles.active=dev
```

The jar contains Spring **and** the built React files. (`mvn clean` only cleans
`target/`; it doesn't touch `static/app/`.)

---

## 3. Run for development (live reload while editing React)

Two processes:

| What | Port |
|---|---|
| Spring (login, data, redirects) | 9010 |
| Vite dev tool (converts `.tsx` on every save) | 5173 |

```bash
# terminal 1 — tell Spring to send users to Vite for React pages
cd angle-app
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
UI_VERSION=react UI_REACT_ORIGIN=http://localhost:5173 mvn spring-boot:run -Dspring-boot.run.profiles=dev

# terminal 2
cd angle-app/frontend
npm run dev
```

Open **http://localhost:9010/**. React pages then load from 5173 and update as you save.

How the two ports talk (`frontend/vite.config.ts`, `frontend/.env.development`):

| Request | Goes to | How |
|---|---|---|
| `/app/...` (React page + JS) | Vite 5173 | served by Vite |
| `/api/...`, `/auth/session` | Spring 9010 | Vite **proxy** forwards it |
| Login / 2FA / sign-up / logout form POSTs | Spring 9010 | posted directly, via `VITE_BACKEND_ORIGIN=http://localhost:9010` |
| Spring redirect to a React page | Vite 5173 | `UI_REACT_ORIGIN=http://localhost:5173` |

The login cookie works on both ports, because cookies ignore the port.

---

## Check that you are on React

- **Address bar:** React pages always have `/app/` in the URL
  (`/dashboard` should turn into `/app/dashboard` by itself).
- **Browser console** (F12 → Console):
  ```js
  location.pathname.startsWith('/app/') ? 'REACT' : 'OLD PAGE'
  ```
- **Network tab** (F12 → Network → reload): `/dashboard` returns 302 to `/app/dashboard`.
  Under *Fetch/XHR* you see React's `/api/...` calls returning JSON.
- **Spring log:**
  ```
  UI mode: REACT — migrated pages redirect to …       (at startup)
  UI react: /dashboard → /app/dashboard (user=admin)  (ReactRedirectConfig)
  React app served: /app/dashboard (user=admin)       (SpaController)
  ```
  If startup says `UI mode: v1`, `UI_VERSION=react` wasn't picked up.

---

## The switch and rolling back

| Setting | Effect |
|---|---|
| `UI_VERSION=react` | Old URLs redirect to React (GET requests only) |
| `UI_VERSION=v1` (default) | Old Thymeleaf pages everywhere; React only at `/app/...` |
| `?classic` on any URL | Old page for that one request, e.g. `/dashboard?classic` |

### Roll back to the old UI

Restart Spring without `UI_VERSION=react` (or with `UI_VERSION=v1`).
The list of redirected pages is `UiProperties.REACT_PAGES`.

---

## Useful commands

```bash
npm run typecheck      # TypeScript check only (frontend/)
npm run build          # typecheck + build into static/app/
curl -u user:pass http://localhost:9010/api/auth/me      # API with Basic auth
curl -u user:pass http://localhost:9010/api/dashboard/summary
```

## Troubleshooting

| Problem | Fix |
|---|---|
| `cannot find symbol setEmail / log` in Maven | You are on JDK 27. Run `export JAVA_HOME=$(/usr/libexec/java_home -v 17)` |
| Still seeing old pages | Start Spring with `UI_VERSION=react` (check the `UI mode:` log line) |
| React change doesn't show (production-style run) | Run `npm run build` again, then restart Spring (it serves the copy made in `target/` at startup) |
| `/app/...` gives 404 or a blank page | Run `npm run build` first, or in dev mode make sure `npm run dev` is running |
| Redirected to `localhost:5173` but nothing is there | Spring was started with `UI_REACT_ORIGIN`: start `npm run dev`, or restart Spring without it |
| React shows "Request failed" / 502 | Spring isn't running on 9010 |
| Login form does nothing / 403 on sign-in | Reload the login page (it fetches a fresh CSRF token from `/auth/session`) |
| Port 5173 or 9010 already in use | `lsof -i :5173` / `lsof -i :9010`, then stop that process |

---

## Adding a new page

1. Spring: add a `@RestController` under `/api/...` that returns JSON.
   (Admin-only data goes under `/api/admin/...`, which requires ROLE_ADMIN.)
2. React: add the API call in `frontend/src/api/`, the page in `frontend/src/pages/`,
   and its route in `frontend/src/router.tsx` (wrap admin pages in `<Admin>`).
3. Sidebar: add it to `frontend/src/layout/nav.ts` with `react: true`
   (and `admin: true` to hide it from non-admins).
4. If an old URL should point to it, add `"/old-path", "/app/new-path"` to
   `UiProperties.REACT_PAGES`. For IDs in the URL use a prefix rule:
   `"/journal/**", "/app/journal/**"` sends `/journal/42/edit` to `/app/journal/42/edit`.
5. Compare with the old page (`/old-path?classic`). Once you're happy, the old
   template and controller can be deleted.
