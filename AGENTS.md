# AGENTS.md – Cetus

Only rules the build cannot check live here. The build checks the rest (Error Prone, `checkModuleGraph`,
`lint/architecture`, `lint/telemetry`, `migrations-check`, `fmt-check`, Trivy, `vp check`); its failures say what to
fix.

## Tooling

- Run every tool through mise: `mise run <task>` (`mise tasks` lists them), otherwise `mise exec -- <tool>`, e.g.
  `mise exec -- ./gradlew :apps:api:test --tests '*InvoiceResourceTest'`.
- Develop and test the API on the JVM; the native image is built and tested in CI.

## Architecture

- Billing emails and notices go out from the worker (`modules/email`, `modules/notifications`). Account emails
  (invitations, password reset, verification) go out from the console (`src/lib/email`), next to the `auth` data.
- `apps/console/src/lib/auth/schema.ts` is edited by hand: `pnpm auth:generate` only shows the columns a plugin needs.
  Then `pnpm db:generate` and `mise run migrate`. Never run `drizzle-kit push` against production.
- A response member that can be null takes `@Schema(nullable = true)`; `OpenApiFilter` marks the rest required.
- After changing `/v1`, run `mise run docs-spec` and commit `openapi.public.json`. API texts and examples are in Spanish.
- A third-party provider goes behind an interface in its own module, through its official Java SDK.
- A migration of your own branch that already ran locally fails Flyway's checksum if edited: add a new one.

## Dependencies

- Upgrade only to versions published at least 7 days ago, unless a critical security fix needs it (pnpm enforces
  this; for Gradle, check Maven Central). After changing a Java dependency, run `mise run gradle-locks`.
- Accept a Trivy finding only after analysing it, in `.trivyignore.yaml` with a `statement` and an `expired_at` a few
  weeks out.

## Testing

- Console e2e tests share one stack: a test that waits for an accepted document onboards its issuer with `uniqueNit()`.
- New console routes need `vite build` or the dev server to regenerate `src/routeTree.gen.ts` before typecheck.
- Do not hardcode IDs in tests.

## DIAN

- When the XSD or a field description contradicts the annex examples or the DIAN validator, follow the examples and
  the validator, and ask before forcing the XSD.
- Credit notes: `cac:DiscrepancyResponse/cbc:Description` is the concept name from annex table 13.2.4 (rule CBF04);
  the issuer's reason goes in `cbc:Note`.
- Take code lists from the annex's "Tablas Referenciadas" spreadsheets and rules from the annex PDF, never from the
  toolbox `Listas de valores/*.gc` files.

## Telemetry

- Never put in telemetry: secrets, API keys, tokens, `Authorization` headers, request or response bodies, or personal
  data of customers and contacts.
- IDs go in spans and logs as `cetus.document.id`, `cetus.account.id`, `cetus.issuer.id`, `cetus.job.id`,
  `cetus.reference.id`, `dian.track_id`. Dashboards and alerts change in `infra/grafana/`, not only in Grafana.

## Code

- Make minimal changes; reuse existing helpers. Model domain states explicitly and parse untyped input at boundaries.
- Name from most to least significant, qualifiers last: `freqMax`, not `maxFreq`.
- Comment only what the code cannot say: a non-obvious constraint or trade-off, never what the code does.
