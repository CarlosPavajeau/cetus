const siteverifyUrl = "https://challenges.cloudflare.com/turnstile/v0/siteverify";

/** Turnstile tokens are at most 2048 characters long. */
const maxTokenLength = 2048;

/**
 * Whether Cloudflare accepts a Turnstile token, for the forms the console's own server functions guard (Better
 * Auth's captcha plugin covers its endpoints). Fails closed: a token Cloudflare cannot check is refused.
 */
export async function verifyCaptcha(
  token: string,
  secret: string,
  remoteIp: string | null,
  fetcher: typeof fetch = fetch,
): Promise<boolean> {
  if (token === "" || token.length > maxTokenLength) {
    return false;
  }
  const body = new URLSearchParams({ secret, response: token });
  if (remoteIp) {
    body.set("remoteip", remoteIp);
  }
  try {
    const response = await fetcher(siteverifyUrl, {
      method: "POST",
      body,
      signal: AbortSignal.timeout(5_000),
    });
    if (!response.ok) {
      console.error(`Turnstile's siteverify answered ${response.status}`);
      return false;
    }
    const result: unknown = await response.json();
    return typeof result === "object" && result !== null && "success" in result
      ? result.success === true
      : false;
  } catch (error) {
    console.error("Could not reach Turnstile's siteverify", error);
    return false;
  }
}
