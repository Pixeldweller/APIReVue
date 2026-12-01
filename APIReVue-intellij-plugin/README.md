# APIReVue

IntelliJ IDEA plugin that reviews the API contract between a **Spring Boot** backend and a **Vue.js** frontend.

> **Version:** 0.1-alpha — targeting IntelliJ IDEA 2025.3+

## What it checks

For every `@RestController` (and `@Controller` + `@ResponseBody`) endpoint:

| Check | Rule |
|---|---|
| **Service naming** | `AuthController` must be consumed by `AuthService` (suffix configurable; `auth.service.ts` counts too) |
| **Calls** | the endpoint is called from that service — `api.get('/…')`, `axios.post(…)`, `fetch(…)`, `axios({ url, method })`; axios `baseURL`s are detected |
| **Models** | `@RequestBody` / response DTOs have a frontend `interface` / `type` / class / JSDoc `@typedef` (`UserDto` may be called `User`) with the same fields and compatible JSON types |
| **Typing** | `api.get<Foo>(…)` matches the DTO the backend returns |
| **Orphans** | frontend calls that hit no backend endpoint |

Results appear in the **APIReVue** tool window (right): ✅ ok · ⚠️ deviation · ❌ missing.
Double-click jumps to the controller / DTO; the context menu also jumps to the frontend element and
**generates** missing services, models (TS interfaces or JSDoc typedefs) and service methods (to the clipboard).

The frontend is found automatically (a folder with a `package.json` containing `vue` next to the backend module or
in the project root) or configured in **Settings → Tools → APIReVue**.

Frontend parsing is text-based, so the plugin also works in IntelliJ IDEA Community (no JavaScript plugin needed).

## Building

`gradle.properties` points `localIdePath` to the installed IDE, so nothing has to be downloaded:

```bash
./gradlew --offline runIde       # sandbox IDE — open ../APIReVue-sample there
./gradlew --offline buildPlugin  # build/distributions/APIReVue-0.1-alpha.zip
```

Remove `localIdePath` to build against the IDE version declared in `build.gradle.kts` instead (downloads it once).
