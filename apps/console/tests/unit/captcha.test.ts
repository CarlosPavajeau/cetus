import { describe, expect, it } from "vite-plus/test";

import { verifyCaptcha } from "~/lib/captcha";

type Call = { url: string; body: URLSearchParams };

/** A siteverify that answers `answer` and records what it was asked. */
function siteverify(answer: () => Response | Promise<Response>) {
  const calls: Call[] = [];
  const fetcher: typeof fetch = async (input, init) => {
    const url = input instanceof Request ? input.url : input.toString();
    const body = init?.body instanceof URLSearchParams ? init.body : new URLSearchParams();
    calls.push({ url, body });
    return answer();
  };
  return { fetcher, calls };
}

describe("verifyCaptcha", () => {
  it("accepts a token Cloudflare accepts, sending the secret and the visitor's IP", async () => {
    const { fetcher, calls } = siteverify(() => Response.json({ success: true }));

    expect(await verifyCaptcha("token", "secret", "203.0.113.7", fetcher)).toBe(true);
    expect(calls).toHaveLength(1);
    expect(calls[0]?.url).toBe("https://challenges.cloudflare.com/turnstile/v0/siteverify");
    expect(Object.fromEntries(calls[0]?.body ?? [])).toEqual({
      secret: "secret",
      response: "token",
      remoteip: "203.0.113.7",
    });
  });

  it("refuses a token Cloudflare refuses", async () => {
    const { fetcher } = siteverify(() =>
      Response.json({ success: false, "error-codes": ["invalid-input-response"] }),
    );

    expect(await verifyCaptcha("token", "secret", null, fetcher)).toBe(false);
  });

  it("refuses a missing or oversized token without asking Cloudflare", async () => {
    const { fetcher, calls } = siteverify(() => Response.json({ success: true }));

    expect(await verifyCaptcha("", "secret", null, fetcher)).toBe(false);
    expect(await verifyCaptcha("x".repeat(2049), "secret", null, fetcher)).toBe(false);
    expect(calls).toHaveLength(0);
  });

  it("fails closed when Cloudflare errs or cannot be reached", async () => {
    const down = siteverify(() => new Response("", { status: 503 }));
    const unreachable = siteverify(() => Promise.reject(new TypeError("fetch failed")));
    const odd = siteverify(() => Response.json({ success: "true" }));

    expect(await verifyCaptcha("token", "secret", null, down.fetcher)).toBe(false);
    expect(await verifyCaptcha("token", "secret", null, unreachable.fetcher)).toBe(false);
    expect(await verifyCaptcha("token", "secret", null, odd.fetcher)).toBe(false);
  });
});
