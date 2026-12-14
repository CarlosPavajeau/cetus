import createOpenApiClient from "openapi-fetch";
import type { components, paths } from "./schema.ts";

export type { components, operations, paths } from "./schema.ts";

/** A schema of the API, by name: `Schema<"InvoiceRequest">`. */
export type Schema<Name extends keyof components["schemas"]> = components["schemas"][Name];

export const DEFAULT_BASE_URL = "https://cetus-api.cantte.com";
export const VERSION = "0.1.0";

export interface ClientOptions {
  /** The API key from the console: `cetus_sandbox_…`, `cetus_test_…` or `cetus_live_…`. */
  apiKey: string;
  /** Defaults to {@link DEFAULT_BASE_URL}. */
  baseUrl?: string;
  /** Retries after a 429, a 5xx or a network error. Defaults to 2; 0 turns them off. */
  maxRetries?: number;
  /** The longest wait before a retry, in milliseconds, Retry-After included. Defaults to 30 000. */
  maxRetryDelayMs?: number;
  /** Defaults to the global fetch. */
  fetch?: typeof fetch;
}

type FieldError = components["schemas"]["FieldError"];
type ProblemDetail = components["schemas"]["ProblemDetail"];

/**
 * An answer outside 2xx. Decide on {@link code}, which is stable; {@link message} is for people and changes.
 * A document the DIAN rejected is not an error: it comes back with `status: "REJECTED"` and `dian.rules[].fixHint`.
 */
export class CetusApiError extends Error {
  override readonly name = "CetusApiError";
  /** The HTTP status. */
  readonly status: number;
  /** The stable error code, such as `invalid_request` or `rate_limited`. */
  readonly code: string;
  /** The invalid fields, only with `invalid_request`. */
  readonly errors: FieldError[];
  /** The request's X-Request-Id, to quote to support. */
  readonly requestId: string | undefined;
  /** The whole problem detail, as the API sent it. */
  readonly problem: Partial<ProblemDetail>;

  constructor(status: number, problem: Partial<ProblemDetail>, requestId: string | undefined) {
    super(problem.detail ?? problem.title ?? `HTTP ${status}`);
    this.status = status;
    this.code = problem.code ?? "error";
    this.errors = problem.errors ?? [];
    this.requestId = requestId;
    this.problem = problem;
  }
}

/** A new Idempotency-Key. Keep it with your order and send it again when you retry the same document. */
export function idempotencyKey(): string {
  return crypto.randomUUID();
}

type ApiResult = { data?: unknown; error?: unknown; response: Response };
type SuccessData<R extends ApiResult> = Extract<R, { error?: never }>["data"];

function unwrap<R extends ApiResult>(result: R): SuccessData<R> {
  const { response } = result;
  if (!response.ok) {
    const problem = (
      typeof result.error === "object" && result.error !== null ? result.error : {}
    ) as Partial<ProblemDetail>;
    throw new CetusApiError(
      response.status,
      problem,
      response.headers.get("x-request-id") ?? undefined,
    );
  }
  return result.data;
}

function unwrapped<A extends unknown[], R extends ApiResult>(
  method: (...args: A) => Promise<R>,
): (...args: A) => Promise<SuccessData<R>> {
  return async (...args) => unwrap(await method(...args));
}

const RETRIED_STATUSES = new Set([429, 500, 502, 503, 504]);
const SAFE_METHODS = new Set(["GET", "HEAD", "PUT", "DELETE"]);

/**
 * A request is repeated only when repeating it cannot create something twice: a 429 was refused before it ran,
 * and GET, PUT, DELETE and creations under an Idempotency-Key give the same result the second time.
 */
function retryable(request: Request, status: number | undefined): boolean {
  if (status === 429) {
    return true;
  }
  if (status !== undefined && !RETRIED_STATUSES.has(status)) {
    return false;
  }
  return SAFE_METHODS.has(request.method) || request.headers.has("idempotency-key");
}

function delayMs(attempt: number, response: Response | undefined, maxDelayMs: number): number {
  const retryAfter = Number(response?.headers.get("retry-after"));
  const wait =
    Number.isFinite(retryAfter) && retryAfter > 0
      ? retryAfter * 1000
      : 500 * 2 ** attempt * (0.5 + Math.random() / 2);
  return Math.min(wait, maxDelayMs);
}

function retryingFetch(base: typeof fetch, maxRetries: number, maxDelayMs: number): typeof fetch {
  return async (input, init) => {
    const request = new Request(input, init);
    for (let attempt = 0; ; attempt++) {
      const last = attempt >= maxRetries;
      let response: Response;
      try {
        response = await base(request.clone());
      } catch (error) {
        if (last || !retryable(request, undefined)) {
          throw error;
        }
        await sleep(delayMs(attempt, undefined, maxDelayMs));
        continue;
      }
      if (last || !retryable(request, response.status)) {
        return response;
      }
      await response.body?.cancel();
      await sleep(delayMs(attempt, response, maxDelayMs));
    }
  };
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * A client of the Cetus API. Paths, parameters and bodies are checked against the OpenAPI spec; each method
 * resolves to the response body or throws {@link CetusApiError}.
 *
 * ```ts
 * const cetus = createClient({ apiKey: process.env.CETUS_API_KEY! });
 * const invoice = await cetus.post("/v1/invoices", {
 *   params: { header: { "Idempotency-Key": order.id } },
 *   body: { issuerId, customer, lines, payment },
 * });
 * ```
 */
export function createClient(options: ClientOptions) {
  if (!options.apiKey) {
    throw new TypeError("apiKey is required");
  }
  const client = createOpenApiClient<paths>({
    baseUrl: options.baseUrl ?? DEFAULT_BASE_URL,
    fetch: retryingFetch(
      options.fetch ?? globalThis.fetch,
      options.maxRetries ?? 2,
      options.maxRetryDelayMs ?? 30_000,
    ),
    headers: {
      Authorization: `Bearer ${options.apiKey}`,
      "User-Agent": `cetus-sdk-typescript/${VERSION}`,
    },
  });
  return {
    get: unwrapped(client.GET),
    post: unwrapped(client.POST),
    put: unwrapped(client.PUT),
    delete: unwrapped(client.DELETE),
  };
}

export type CetusClient = ReturnType<typeof createClient>;
