// Runs the SDK against a real API with a sandbox or test key: issuers, an invoice under an Idempotency-Key (sent twice),
// its final status and XML, a customer's create/get/delete and a typed 404.
//
//   CETUS_API_URL=http://localhost:8180 CETUS_API_KEY=cetus_… pnpm smoke

import assert from "node:assert/strict";
import { CetusApiError, createClient, idempotencyKey, type Schema } from "../src/index.ts";

const apiKey = process.env.CETUS_API_KEY;
if (!apiKey) {
  throw new Error("CETUS_API_KEY is required");
}
const cetus = createClient({ apiKey, baseUrl: process.env.CETUS_API_URL });

const issuers = await cetus.get("/v1/issuers");
const issuer = issuers[0];
assert.ok(issuer, "the account has no issuer");
console.log(`issuer ${issuer.id}`);

const body: Schema<"InvoiceRequest"> = {
  issuerId: issuer.id,
  customer: {
    personType: "NATURAL_PERSON",
    identificationType: "CITIZEN_ID",
    identificationNumber: "1020304050",
    legalName: "Cliente SDK",
  },
  payment: { method: "CASH", meansCode: "10" },
  lines: [
    {
      itemCode: "SERV-1",
      description: "Servicio",
      quantity: 1,
      unitPrice: 100000,
      taxes: [{ type: "IVA", percent: 19 }],
    },
  ],
};
const key = idempotencyKey();
const created = await cetus.post("/v1/invoices", {
  params: { header: { "Idempotency-Key": key } },
  body,
});
const replayed = await cetus.post("/v1/invoices", {
  params: { header: { "Idempotency-Key": key } },
  body,
});
assert.equal(replayed.id, created.id, "the same Idempotency-Key must return the same invoice");
console.log(`invoice ${created.id} ${created.status}`);

let invoice = created;
for (let i = 0; i < 60 && !["ACCEPTED", "REJECTED", "FAILED"].includes(invoice.status); i++) {
  await new Promise((resolve) => setTimeout(resolve, 1000));
  invoice = await cetus.get("/v1/invoices/{id}", { params: { path: { id: created.id } } });
}
console.log(`invoice ${invoice.id} ${invoice.status} ${invoice.number ?? ""}`);
if (invoice.status === "ACCEPTED") {
  const xml = await cetus.get("/v1/invoices/{id}/files/{file}", {
    params: { path: { id: invoice.id, file: "xml" } },
  });
  assert.ok(xml.url, "no XML URL");
  console.log("xml url ok");
} else {
  console.log(JSON.stringify(invoice.dian, null, 2));
}

const customer = await cetus.post("/v1/customers", {
  body: {
    personType: "NATURAL_PERSON",
    identificationType: "CITIZEN_ID",
    identificationNumber: String(Date.now()).slice(-10),
    legalName: "Cliente SDK",
  },
});
const read = await cetus.get("/v1/customers/{id}", { params: { path: { id: customer.id } } });
assert.equal(read.legalName, "Cliente SDK");
await cetus.delete("/v1/customers/{id}", { params: { path: { id: customer.id } } });
console.log(`customer ${customer.id} created, read and deleted`);

const missing = await cetus
  .get("/v1/customers/{id}", { params: { path: { id: customer.id } } })
  .catch((error: unknown) => error);
assert.ok(
  missing instanceof CetusApiError && missing.status === 404,
  `expected a 404, got ${String(missing)}`,
);
console.log(`404 → ${missing.code}`);
console.log("smoke ok");
