# APIReVue Sample

Spring Boot backend + Vue.js frontend to try out the **APIReVue** IntelliJ plugin.
The frontend is deliberately out of sync with the backend in a few places, so every status shows up.

```
APIReVue-sample/
├── pom.xml        aggregator (open this folder in IntelliJ)
├── backend/       Spring Boot 3.5, Maven, Java 21
└── frontend/      Vue 3 + Vite + TypeScript + axios
```

## Build

| Command (in `backend/`) | What happens |
|---|---|
| `mvn package` | builds the frontend (`npm install` + `npm run build`) and packs `frontend/dist` into the jar under `static/` |
| `mvn -o -DskipFrontend package` | backend only, works offline |
| `mvn -o -DskipFrontend spring-boot:run` | starts the backend on http://localhost:8080 |
| `mvn -Pboot4 ...` | the same against **Spring Boot 4.x** (Spring Security 7, Jackson 3, JUnit 6) instead of 3.5 |

The first frontend build downloads Node.js (into `frontend/node/`) and the npm packages (into `frontend/node_modules/`);
afterwards both are reused. The same commands exist as run configurations in `.run/`.
The first backend build needs network access once (Spring Security, jjwt; for `-Pboot4` the Boot 4 artifacts).

## Security

Stateless JWT authentication (`security/`), the same sources compile against Spring Boot 3.x and 4.x:

- `JwtAuthFilter` runs before `UsernamePasswordAuthenticationFilter`; it takes the access token from
  `Authorization: Bearer …` or the HttpOnly `accessToken` cookie, answers `/api/**` without a token with 401
  and rejects bodies above `app.max-payload-bytes` with 413.
- `POST /api/auth/login` returns the token in the body (the frontend stores it) and sets `accessToken` / `refreshToken` cookies.
- URL rules in `SecurityConfig` (`.../unauthenticated/...` is public), endpoint rules via `@PreAuthorize` / `@Secured`:

| Login (user / password) | Roles | May additionally … |
|---|---|---|
| `alice` / `alice` | USER | order (`POST /api/orders`) |
| `manager` / `manager` | MANAGER, USER | see all orders, create products, read users |
| `admin` / `admin` | ADMIN, USER | everything incl. changing / deleting users |

| Controller | Rules |
|---|---|
| `AuthController` | login/logout public, `me` → `isAuthenticated()` |
| `UserController` | class `hasRole('ADMIN')`, reading overridden with `hasAnyRole('ADMIN', 'MANAGER')` |
| `OrderController` | SpEL type references: `hasAnyRole(T(…RoleType).MANAGER.name(), T(…RoleType).ADMIN.name())`, `isAuthenticated()`, `hasAuthority(T(…Roles).ROLE_USER)` |
| `ProductController` | `/unauthenticated/catalog` public, reading `isAuthenticated()`, create `@Secured({Roles.ROLE_MANAGER, Roles.ROLE_ADMIN})` |

APIReVue's **Generate WAF Training Tests** derives the logins ADMIN, MANAGER, USER and AUTHENTICATED from these rules.

Frontend development: `cd frontend && npm run dev` — Vite proxies `/api` to the backend on port 8080.

## What APIReVue reports

| Controller | Frontend | Expected result |
|---|---|---|
| `AuthController` | `AuthService.ts` | ✅ service, calls and models match |
| `UserController` | `UserApi.ts` | ⚠️ naming (expected `UserService`), `DELETE` not called, `UpdateUserRequest` differs (`mail`/`email`, `age` type) |
| `OrderController` | `OrderService.ts` | ⚠️ `GET /api/orders` not called, `findById` typed as `OrderSummary`, `cancel` calls an endpoint that does not exist |
| `ProductController` | — | ❌ no `ProductService`, no `ProductDto` model, `ProductList.vue` calls `fetch` (public catalogue) directly → use *Generate* |
