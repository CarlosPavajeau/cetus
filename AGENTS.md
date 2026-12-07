# AGENTS.md – Cetus

Only rules the build cannot check live here. The build checks the rest (Error Prone, `checkModuleGraph`,
`lint/architecture`, `lint/telemetry`, `migrations-check`, `fmt-check`, Trivy, `vp check`); its failures say what to
fix.

## Tooling

- Run every tool through mise: `mise run <task>` (`mise tasks` lists them), otherwise `mise exec -- <tool>`, e.g.
  `mise exec -- ./gradlew :apps:api:test --tests '*InvoiceResourceTest'`.
- Develop and test the API on the JVM; the native image is built and tested in CI.

## Dependencies

- Upgrade only to versions published at least 7 days ago, unless a critical security fix needs it (pnpm enforces
  this; for Gradle, check Maven Central). After changing a Java dependency, run `mise run gradle-locks`.
- Accept a Trivy finding only after analysing it, in `.trivyignore.yaml` with a `statement` and an `expired_at` a few
  weeks out.

## DIAN

- When the XSD or a field description contradicts the annex examples or the DIAN validator, follow the examples and
  the validator, and ask before forcing the XSD.
- Credit notes: `cac:DiscrepancyResponse/cbc:Description` is the concept name from annex table 13.2.4 (rule CBF04);
  the issuer's reason goes in `cbc:Note`.
- Take code lists from the annex's "Tablas Referenciadas" spreadsheets and rules from the annex PDF, never from the
  toolbox `Listas de valores/*.gc` files.

