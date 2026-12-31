# Cetus para TypeScript

Cliente de la API pública de Cetus (`/v1`), generado de su especificación OpenAPI. Las rutas, los parámetros y los
cuerpos se revisan contra la especificación al compilar.

```sh
npm install cetus-sdk
```

```ts
import { CetusApiError, createClient, idempotencyKey } from "cetus-sdk";

const cetus = createClient({ apiKey: process.env.CETUS_API_KEY! });

const invoice = await cetus.post("/v1/invoices", {
  params: { header: { "Idempotency-Key": order.id } },
  body: { issuerId, customer, lines, payment },
});

const current = await cetus.get("/v1/invoices/{id}", { params: { path: { id: invoice.id } } });
if (current.status === "REJECTED") {
  for (const rule of current.dian?.rules ?? []) {
    console.log(rule.code, rule.message, rule.fixHint?.action);
  }
}
```

- **Llave**: la que creas en la consola. Su prefijo decide el ambiente (`cetus_sandbox_`, `cetus_test_`, `cetus_live_`).
- **Respuestas**: cada método devuelve el cuerpo de la respuesta. Fuera de 2xx lanza `CetusApiError` con `status`,
  `code` (decide según este campo), `errors` (los campos inválidos) y `requestId`.
- **Rechazos de la DIAN**: no son errores. La factura llega con `status: "REJECTED"` y, en `dian.rules`, cada regla
  con su `fixHint`: causa, acción y el campo a corregir.
- **Reintentos**: repite hasta 2 veces (`maxRetries`) tras un 429, un 5xx o un fallo de red, respetando
  `Retry-After`. Una creación solo se repite si lleva `Idempotency-Key`, así nunca emite dos documentos; un 429 se
  repite siempre, porque Cetus lo rechazó antes de procesarlo.
- **Idempotency-Key**: usa el identificador de tu pedido, o `idempotencyKey()` si no tienes uno, y guárdalo para
  repetir la misma emisión.
- **Tipos**: `Schema<"InvoiceRequest">` y los demás esquemas de la especificación.

Opciones de `createClient`: `apiKey`, `baseUrl` (por defecto `https://cetus-api.cantte.com`), `maxRetries`,
`maxRetryDelayMs` y `fetch`. Necesita Node 20 o un navegador moderno.

## Desarrollo

```sh
pnpm generate   # src/schema.ts desde apps/docs/public/openapi.public.json (mise run sdks regenera los dos SDK)
pnpm test       # pruebas con un fetch simulado
pnpm typecheck
CETUS_API_URL=http://localhost:8080 CETUS_API_KEY=cetus_sandbox_… pnpm smoke   # contra una API real
```

`src/schema.ts` es generado: no lo edites. CI falla si no coincide con la especificación.
