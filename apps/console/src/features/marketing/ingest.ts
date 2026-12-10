/** Larger than any batch of events PostHog's SDK sends (it splits them well below this). */
export const ingestMaxBody = 1024 * 1024;

/**
 * The paths posthog-js 1.x calls with this configuration (no session recording, no surveys): events, flags,
 * remote config and its lazy-loaded scripts. Anything else is not forwarded.
 */
const allowedPath =
  /^(?:(?:e|i\/v0\/e|flags|decide)\/?|(?:static|array)\/[A-Za-z0-9_.-]+(?:\/[A-Za-z0-9_.-]+)*)$/;

export function ingestPathAllowed(path: string): boolean {
  return allowedPath.test(path) && !path.split("/").includes("..");
}

/**
 * The request's body, or `null` when it is larger than `max`: refused by its Content-Length when it declares one,
 * and cut while streaming when it does not or lies.
 */
export async function readCappedBody(request: Request, max: number): Promise<ArrayBuffer | null> {
  const declared = request.headers.get("content-length");
  if (declared !== null && !(Number(declared) <= max)) {
    return null;
  }
  if (request.body === null) {
    return new ArrayBuffer(0);
  }
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    // oxlint-disable-next-line no-await-in-loop -- a stream is read one chunk after another
    const { done, value } = await reader.read();
    if (done) {
      break;
    }
    size += value.byteLength;
    if (size > max) {
      // oxlint-disable-next-line no-await-in-loop -- runs once, on the way out
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const body = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) {
    body.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return body.buffer;
}
