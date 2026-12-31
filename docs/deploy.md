# Despliegue

Producción corre en Railway, con AWS (KMS y S3) para secretos y documentos, Cloudflare delante de la consola y
Resend para el correo. `.github/workflows/deploy.yml` despliega desde `main` con `scripts/railway-deploy.sh`, un servicio tras otro: la API
(que aplica las migraciones), después el worker y por último la consola, para que la consola no ofrezca algo que
el worker todavía no procesa.
La documentación es un sitio estático en Cloudflare Pages.

## Railway

Tres servicios (`console`, `api` y `worker`) desde el mismo repositorio, cada uno construido con su Dockerfile
desde la raíz. Los Dockerfiles de Java separan en capas el wrapper de Gradle, las dependencias
(`resolveDependencies`) y el código, así que un cambio en la consola no recompila Java y uno en el código Java
no vuelve a descargar dependencias.

| Servicio | Dockerfile | Health check | Pre-deploy | Dominio |
|---|---|---|---|---|
| console | `apps/console/Dockerfile` | `/sign-in` | `pnpm db:migrate` | `cetus.cantte.com` |
| api | `apps/api/Dockerfile` | `/q/health/ready` | — (Flyway migra al arrancar) | `cetus-api.cantte.com` |
| worker | `apps/worker/Dockerfile` | `/q/health/ready` | — | — |

Todo el proyecto se describe en `.railway/railway.ts` (Infrastructure as Code de Railway): fuente, Dockerfile,
health checks, pre-deploy, réplicas, recursos y variables. Railway **no** lo lee al desplegar; se aplica con su
CLI (5.42.1 o superior):

```bash
railway login && railway link          # una vez: elige el proyecto y el entorno
railway config plan                    # muestra qué cambiaría
railway config apply                   # lo aplica, pidiendo confirmación
```

Los secretos van como `preserve()`: su valor solo vive en Railway (cárgalos *sealed* en el panel), nunca en el
archivo. Toda variable que use un servicio debe estar en `railway.ts`; `plan` muestra como eliminación cualquier
variable que exista en Railway y no esté ahí.

### Variables

| Servicio | Variables |
|---|---|
| api y worker | `CETUS_DB_URL`, `CETUS_DB_USER`, `CETUS_DB_PASSWORD`, `CETUS_KMS_KEY_ID`, `CETUS_DOCUMENTS_BUCKET`, `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` (cada servicio con su propio usuario IAM) |
| api | `CETUS_DB_MIGRATION_URL` (la misma base en el puerto 5432, para Flyway), `CETUS_AUTH_JWKS_URL` (URL privada de la consola), `CETUS_AUTH_ISSUER` (igual a `BETTER_AUTH_URL`), `RESEND_WEBHOOK_SECRET`, `CETUS_VALKEY_URL` (URL privada de Valkey) |
| valkey | `VALKEY_PASSWORD` (aleatorio en hexadecimal, p. ej. `openssl rand -hex 32`, *sealed*: va sin codificar en la URL de la API) |
| worker | `CETUS_JOBS_LISTEN_URL` (la misma base en el puerto 5432, para el `LISTEN` de la cola), `RESEND_API_KEY`, `CETUS_EMAIL_FROM`, `CETUS_EMAIL_TEST_RECIPIENT`, `CETUS_OPS_ALERT_EMAIL` |
| console | `DATABASE_URL`, `BETTER_AUTH_SECRET`, `BETTER_AUTH_URL`, `CETUS_API_URL` (URL privada de la API), `CETUS_EDGE_SECRET`, `RESEND_API_KEY`, `CETUS_AUTH_EMAIL_FROM` |

Las URL privadas se arman con referencias, p. ej. `http://${{api.RAILWAY_PRIVATE_DOMAIN}}:${{api.PORT}}`. En el
perfil `prod`, la API y el worker escuchan en `::` (la red privada de Railway es IPv6) y escriben logs en JSON.
Las variables opcionales de operación están en [Operación](operations.md).

## Documentación (Cloudflare Pages)

`apps/docs` se publica como sitio estático en el proyecto de Pages `cetus-docs`, con el dominio
`cetus-docs.cantte.com` (un subdominio de primer nivel, cubierto por el certificado universal de
Cloudflare). No usa la integración de Git de Pages: lo despliega GitHub Actions con `wrangler`.

- **Producción:** el job `docs` de `deploy.yml`, cuando un push a `main` toca `apps/docs`.
- **Vistas previas:** `docs.yml` despliega cada pull request como rama del proyecto y deja la URL en el
  resumen del job.
- **Secretos del repositorio:** `CLOUDFLARE_API_TOKEN` (permiso *Cloudflare Pages: Edit*) y
  `CLOUDFLARE_ACCOUNT_ID`.
- **Una vez, a mano:** crear el proyecto (`wrangler pages project create cetus-docs --production-branch main`)
  y agregarle el dominio personalizado en el panel de Pages.
- `apps/docs/public/_headers` fija la caché: los recursos con hash son inmutables y el resto se revalida.

El botón de probar peticiones de la referencia llama a la API desde el navegador. La API acepta por CORS
solo el origen de la documentación (`CETUS_DOCS_ORIGIN`, por defecto `https://cetus-docs.cantte.com`), y en
desarrollo `localhost:3001`.

## SDKs (npm y PyPI)

`.github/workflows/release-sdks.yml` publica `cetus-sdk` en npm y en PyPI, con la misma versión, al subir una
etiqueta `sdks-vX.Y.Z`. No hay tokens: cada registro confía en ese archivo y en su ambiente de GitHub (`npm` y
`pypi`) por OIDC (*trusted publishing*).

Para publicar una versión:

1. En un PR, `mise run sdks-version 0.2.0`, y fusionarlo.
2. En `main` actualizada: `git tag sdks-v0.2.0 && git push origin sdks-v0.2.0`.

Una versión publicada no se puede reemplazar: un error se corrige con otra versión. Si falla solo uno de los dos
registros, se repite ese job (*Re-run failed jobs*).

- **Una vez, en PyPI** ([Publishing](https://pypi.org/manage/account/publishing/)): agregar un *pending publisher* de
  GitHub con proyecto `cetus-sdk`, dueño `CarlosPavajeau`, repositorio `cetus`, workflow `release-sdks.yml` y ambiente
  `pypi`. No reserva el nombre hasta la primera publicación.
- **Una vez, en npm:** el paquete debe existir antes de configurar la confianza, así que la primera versión, la
  preliminar `0.1.0-rc.0`, se publica a mano: `mise run sdks-build`, cambiar la versión en una copia del paquete y
  `npm publish --tag next` desde ella (npm exige `--tag` en una preliminar). Después, con 2FA activo en la cuenta y
  npm 11.15 o superior (`mise exec -- npm`),
  `npm trust github cetus-sdk --file release-sdks.yml --repo CarlosPavajeau/cetus --env npm --allow-publish`. La
  configuración vence si no publica nada en 2 días.
- **Una vez, en GitHub:** crear los ambientes `npm` y `pypi`, limitados a las etiquetas `sdks-v*`.

## Red

- `/console/*` y `/q/*` solo responden a hosts privados (`cetus.private-hosts`): la red privada de Railway
  (`*.railway.internal`), `localhost` y el health check de Railway. Por el dominio público responden 404.
- La consola solo atiende el dominio público si la petición pasó por Cloudflare: una Transform Rule de
  `cetus.cantte.com` agrega el header `X-Cetus-Edge-Secret` con el valor de `CETUS_EDGE_SECRET`, y sin él la
  consola responde 403 (el edge de Railway también responde a ese dominio si se le llama directo). La red
  privada, `localhost` y el health check no lo necesitan. Así `CF-Connecting-IP`, que alimenta el rate limit de
  Better Auth y el audit log, no se puede falsificar.
- La API hace lo mismo con `cetus-api.cantte.com` cuando tiene `CETUS_EDGE_SECRET` (al menos 32 caracteres;
  uno distinto al de la consola): sin el header responde 403 antes de leer el cuerpo o buscar la llave. Con el
  secreto activo, la API toma la IP del cliente de `CF-Connecting-IP` para el audit log y para limitar las
  llaves rechazadas por IP (`CETUS_UNAUTHORIZED_RATE_LIMIT_PER_MINUTE`/`_BURST`, 20 y 20 por defecto: después
  responde 429 sin consultar la BD). Sin el secreto la API ve la IP del proxy de Railway, así que ese límite no
  se aplica.

### Rate limits compartidos

Los límites deben valer igual con una réplica que con varias:

- **API:** sus limitadores (por llave, por cuenta, llaves rechazadas por IP y lotes) toman de buckets en
  Valkey (`SharedRateLimiter`), un servicio de Railway solo en la red privada, sin volumen: un reinicio deja los
  buckets llenos. La API lo encuentra en `CETUS_VALKEY_URL`. La excepción es un bucket que no se rellena (tasa 0):
  queda en la memoria de cada réplica, así que con N réplicas admite N veces su ráfaga. Ninguna configuración
  actual usa tasa 0.
  - Sin `CETUS_VALKEY_URL`, cada réplica cuenta en su memoria siempre.
  - Si Valkey falla o no responde en `CETUS_VALKEY_TIMEOUT` (100 ms por defecto), la réplica cuenta en su memoria
    y deja de preguntarle durante 10 s. Pasados los 10 s, una sola petición vuelve a probar Valkey: si responde,
    se vuelve a compartir; si falla, empieza otra pausa de 10 s. No hay un plazo fijo de recuperación.
  - La caída de Valkey por sí sola nunca da 429 ni 500, pero el bucket local sí puede agotarse y dar 429, como
    cualquier límite.
  - `cetus.rate-limit.fallbacks` suma 1 por cada llamada a Valkey que falla, sondeos incluidos. No cuenta las
    peticiones atendidas en memoria durante la pausa ni las de una réplica sin `CETUS_VALKEY_URL`.
- **Consola:** Better Auth guarda sus contadores en `auth.rate_limit` (`storage: "database"`), solo en
  producción. Los topes de correo por dirección ya estaban en `auth.email_quota`.
- Quedan por réplica, a propósito: el bloqueo de una IP que ya pasó su límite (cuesta una búsqueda por réplica), las
  cachés de llaves y el límite de `isResetTokenValid` en la consola (10 por minuto por IP, para no escribir en la
  BD en cada consulta).

### Cloudflare para la API

No hay IaC de Cloudflare: estas reglas se crean a mano en la zona `cantte.com`.

1. **Proxy:** el registro DNS de `cetus-api.cantte.com` debe estar *Proxied* (nube naranja). En Railway, la API
   solo debe tener el dominio personalizado; si tiene un dominio `*.up.railway.app` generado, eliminarlo.
2. **Transform Rule** (*Rules → Transform Rules → Modify Request Header*): si el hostname es
   `cetus-api.cantte.com`, *Set static* `X-Cetus-Edge-Secret` con el valor del secreto.
3. **Activar el secreto, en este orden:** primero la Transform Rule, después `CETUS_EDGE_SECRET` en la API (con
   el mismo valor) y redesplegarla. Si la variable llega antes que la regla, toda la API pública responde 403.
   Recién desplegada, `curl -i https://cetus-api.cantte.com/status` debe dar 200; si da 403, borrar la variable
   y redesplegar revierte el cambio.
   **Rotar:** `CETUS_EDGE_SECRET` acepta varios valores separados por comas. Poner `actual,nuevo` y redesplegar,
   cambiar la Transform Rule al nuevo, y después dejar solo `nuevo` y redesplegar. Ninguna petición recibe 403 en
   el cambio.
4. **Rate limiting** (*Security → Security rules → Rate limiting rules*), regla `Cetus API v1 per IP`: si el
   hostname es `cetus-api.cantte.com` y la ruta empieza por `/v1/`, más de 100 peticiones por IP en 10 s se
   bloquean (429) durante 10 s. El plan Free permite una sola regla, con periodo y bloqueo de 10 s; con más
   reglas, agregar una mucho más baja para `/internal/*` (Wompi y Resend envían pocos eventos por minuto).
5. **Caché** (*Caching → Cache Rules*), regla `Cetus API public plans`: `/public/plans` de ese hostname es
   *Eligible for cache* y respeta el `Cache-Control: max-age=300` del origen (Cloudflare no guarda JSON sin
   una regla). `/status` no se cachea en el edge: no envía `Cache-Control`, el TTL mínimo del plan Free es
   largo, y la API ya guarda su resultado 30 s.

**Comprobar:** `curl -i https://cetus-api.cantte.com/status` da 200; `curl -i` al origen sin el header (la IP o el
dominio de Railway, con `-H 'Host: cetus-api.cantte.com'`) da 403; una ráfaga de 200 peticiones por segundo desde
una IP a `/v1/*` termina bloqueada en Cloudflare y no aparece en Grafana.

## AWS

`infra/aws/` tiene las políticas IAM de mínimo privilegio de cada servicio (`iam-cetus-prod-*.json`) y el ciclo
de vida del bucket (`s3-lifecycle.json`). La API sella secretos (`kms:GenerateDataKey`) y el worker los abre
(`kms:Decrypt`); el worker también sella la clave técnica que trae de la DIAN (GetNumberingRange), así que tiene
los dos permisos.

- El bucket debe crearse con Object Lock habilitado y **sin** retención por defecto: el worker fija la retención
  de cada documento (ver [Operación](operations.md#retención)).
- El sandbox firma con un certificado autofirmado de Cetus, sellado en
  `certificates/sandbox/cetus-sandbox.p12.sealed` y con su contraseña en
  `certificates/sandbox/cetus-sandbox.password.sealed`. Sus documentos se guardan sin Object Lock en
  `documents/sandbox/`: el worker los borra a los 10 días (`s3:DeleteObject` solo sobre ese prefijo) y la regla
  `sandbox-documents` del ciclo de vida recoge lo que quede. El bucket tiene versionado: borrar deja una versión
  anterior, que esa regla elimina al día siguiente.
- Las exportaciones de documentos van en `exports/`: el worker sube y borra sus archivos (`s3:PutObject`,
  `s3:DeleteObject`) y la API firma sus descargas (`s3:GetObject`). La retención de datos los borra a los 7 días;
  la regla `document-exports` del ciclo de vida recoge a los 10 lo que un intento fallido haya dejado.

## Correo (Resend)

Cuando la DIAN acepta un documento, el worker arma el `AttachedDocument` firmado y el PDF y los envía en un zip
al adquiriente. Con la misma configuración envía los avisos a los contactos de la cuenta y las alertas
operativas.

| Variable | Servicio | Uso |
|---|---|---|
| `RESEND_API_KEY` | worker | Llave con permiso solo de envío, una por ambiente |
| `CETUS_EMAIL_FROM` | worker | Remitente en el dominio verificado, p. ej. `Facturas <facturas@facturas.midominio.com>` |
| `CETUS_EMAIL_TEST_RECIPIENT` | worker | Buzón que recibe los documentos TEST en lugar del adquiriente |
| `RESEND_WEBHOOK_SECRET` | api | Secreto `whsec_…` del webhook de eventos |
| `RESEND_API_KEY` | console | Otra llave solo de envío, para los correos de la cuenta (invitaciones) |
| `CETUS_AUTH_EMAIL_FROM` | console | Remitente de esos correos, p. ej. `Cetus <cuentas@cetus.midominio.com>` |

Sin `RESEND_API_KEY` o `CETUS_EMAIL_FROM`, la entrega queda `SKIPPED`. La consola envía los correos de la cuenta
(invitaciones a una organización) con su propia llave; sin ella los escribe en el log y la invitación sigue
mostrando su enlace para copiar. En Resend:

1. Verifica un subdominio dedicado (p. ej. `facturas.midominio.com`) con los registros SPF y DKIM que muestra el
   panel, y agrega una política DMARC.
2. Crea el webhook hacia `https://<api>/internal/email-events` con los eventos `email.delivered`,
   `email.bounced`, `email.complained` y `email.failed`. Copia su secreto en `RESEND_WEBHOOK_SECRET`.

Las entregas aparecen en `deliveries` de `GET /v1/{invoices|credit-notes|debit-notes}/{id}`. Los archivos se
descargan con `GET /v1/{invoices|credit-notes|debit-notes}/{id}/files/{xml|pdf|attached-document}`, que responde
una URL prefirmada de S3 válida por 5 minutos.
