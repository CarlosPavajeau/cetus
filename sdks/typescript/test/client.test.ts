import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { CetusApiError, createClient, idempotencyKey } from "../src/index.ts";

type Answer = Response | Error;

/** A fetch that records each request and answers from the list, in order. */
function fakeFetch(...answers: Answer[]) {
  const requests: { method: string; url: string; headers: Headers; body: string }[] = [];
  const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const request = new Request(input, init);
    requests.push({
      method: request.method,
      url: request.url,
      headers: request.headers,
      body: await request.text(),
    });
    const answer = answers.shift();
    if (answer === undefined) {
      throw new Error("unexpected request");
    }
    if (answer instanceof Error) {
      throw answer;
    }
    return answer;
  };
  return { fetch: fetch as typeof globalThis.fetch, requests };
}

function json(status: number, body: unknown, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...headers },
  });
}

const problem = (status: number, code: string, extra: object = {}) =>
  json(status, {
    type: `https://cetus-docs.cantte.com/errores#${code}`,
    title: "x",
    status,
    instance: "/v1",
    code,
    ...extra,
  });

const ISSUER = "6f1c2a3e-4b5d-4e6f-8a9b-0c1d2e3f4a5b";

function client(fetch: typeof globalThis.fetch, maxRetries = 2) {
  return createClient({
    apiKey: "cetus_sandbox_key",
    baseUrl: "https://api.test",
    fetch,
    maxRetries,
    maxRetryDelayMs: 1,
  });
}

describe("createClient", () => {
  it("sends the API key and resolves to the response body", async () => {
    const { fetch, requests } = fakeFetch(json(200, { id: ISSUER, name: "Tienda" }));

    const issuer = await client(fetch).get("/v1/issuers/{id}", {
      params: { path: { id: ISSUER } },
    });

    assert.deepEqual(issuer, { id: ISSUER, name: "Tienda" });
    assert.equal(requests[0]?.url, `https://api.test/v1/issuers/${ISSUER}`);
    assert.equal(requests[0]?.headers.get("authorization"), "Bearer cetus_sandbox_key");
    assert.match(requests[0]?.headers.get("user-agent") ?? "", /^cetus-sdk-typescript\//);
  });

  it("throws CetusApiError with the code, the invalid fields and the request id", async () => {
    const errors = [{ field: "customer.email", message: "must be a well-formed email address" }];
    const { fetch, requests } = fakeFetch(
      new Response(
        JSON.stringify({
          title: "Bad Request",
          status: 400,
          instance: "/v1/customers",
          code: "invalid_request",
          detail: "Invalid request",
          errors,
        }),
        {
          status: 400,
          headers: { "Content-Type": "application/problem+json", "X-Request-Id": "req-1" },
        },
      ),
    );

    const error = await client(fetch)
      .post("/v1/customers", { body: {} as never })
      .catch((e: unknown) => e);

    assert.ok(error instanceof CetusApiError);
    assert.equal(error.status, 400);
    assert.equal(error.code, "invalid_request");
    assert.equal(error.message, "Invalid request");
    assert.deepEqual(error.errors, errors);
    assert.equal(error.requestId, "req-1");
    assert.equal(requests.length, 1, "a 400 is not retried");
  });

  it("retries a 429 even on a creation without Idempotency-Key, since it was refused before it ran", async () => {
    const { fetch, requests } = fakeFetch(
      problem(429, "rate_limited", {}),
      json(201, { id: ISSUER }),
    );

    const customer = await client(fetch).post("/v1/customers", { body: { name: "Ana" } as never });

    assert.deepEqual(customer, { id: ISSUER });
    assert.equal(requests.length, 2);
    assert.equal(requests[1]?.body, JSON.stringify({ name: "Ana" }));
  });

  it("retries a 5xx on a creation under an Idempotency-Key with the same key and body", async () => {
    const key = idempotencyKey();
    const { fetch, requests } = fakeFetch(
      problem(503, "unavailable"),
      new TypeError("fetch failed"),
      json(202, { id: ISSUER, status: "PENDING" }),
    );

    const invoice = await client(fetch).post("/v1/invoices", {
      params: { header: { "Idempotency-Key": key } },
      body: { issuerId: ISSUER } as never,
    });

    assert.deepEqual(invoice, { id: ISSUER, status: "PENDING" });
    assert.equal(requests.length, 3);
    for (const request of requests) {
      assert.equal(request.headers.get("idempotency-key"), key);
      assert.equal(request.body, JSON.stringify({ issuerId: ISSUER }));
    }
  });

  it("does not retry a 5xx or a network error on a creation without Idempotency-Key", async () => {
    const first = fakeFetch(problem(500, "internal_error"));
    await assert.rejects(
      client(first.fetch).post("/v1/products", { body: {} as never }),
      CetusApiError,
    );
    assert.equal(first.requests.length, 1);

    const second = fakeFetch(new TypeError("fetch failed"));
    await assert.rejects(
      client(second.fetch).post("/v1/products", { body: {} as never }),
      TypeError,
    );
    assert.equal(second.requests.length, 1);
  });

  it("gives up after maxRetries and throws the last answer", async () => {
    const { fetch, requests } = fakeFetch(problem(502, "a"), problem(502, "b"), problem(502, "c"));

    const error = await client(fetch)
      .get("/v1/issuers")
      .catch((e: unknown) => e);

    assert.ok(error instanceof CetusApiError);
    assert.equal(error.code, "c");
    assert.equal(requests.length, 3);
  });

  it("sends each request once with maxRetries 0", async () => {
    const { fetch, requests } = fakeFetch(problem(429, "rate_limited"));

    await assert.rejects(client(fetch, 0).get("/v1/issuers"), { code: "rate_limited" });
    assert.equal(requests.length, 1);
  });

  it("refuses an empty API key", () => {
    assert.throws(() => createClient({ apiKey: "" }), TypeError);
  });
});
