import { describe, expect, it } from "vite-plus/test";

import { ingestPathAllowed, readCappedBody } from "~/features/marketing/ingest";

function streamed(chunks: number[], headers: Record<string, string> = {}): Request {
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const size of chunks) {
        controller.enqueue(new Uint8Array(size).fill(1));
      }
      controller.close();
    },
  });
  return new Request("https://cetus.test/ingest/e/", {
    method: "POST",
    body: stream,
    headers,
    // @ts-expect-error Node's fetch needs it for a streamed body; the DOM types lack it.
    duplex: "half",
  });
}

describe("ingestPathAllowed", () => {
  it.each([
    "e",
    "e/",
    "i/v0/e/",
    "flags/",
    "decide/",
    "static/array.js",
    "static/1.455.4/surveys.js",
    "array/phc_abc/config",
    "array/phc_abc/config.js",
  ])("forwards the SDK's path %s", (path) => {
    expect(ingestPathAllowed(path)).toBe(true);
  });

  it.each([
    "",
    "s/",
    "api/projects/1",
    "capture/",
    "batch/",
    "static/../api",
    "array/../../admin",
    "e/x",
    "static/a?b",
  ])("refuses %s", (path) => {
    expect(ingestPathAllowed(path)).toBe(false);
  });
});

describe("readCappedBody", () => {
  it("returns a body within the cap", async () => {
    const body = await readCappedBody(streamed([600, 400]), 1000);

    expect(body?.byteLength).toBe(1000);
  });

  it("refuses a declared Content-Length over the cap without reading", async () => {
    const request = new Request("https://cetus.test/ingest/e/", {
      method: "POST",
      body: "x".repeat(10),
      headers: { "content-length": "2000" },
    });

    expect(await readCappedBody(request, 1000)).toBeNull();
    expect(request.bodyUsed).toBe(false);
  });

  it("cuts a stream that goes over the cap", async () => {
    expect(await readCappedBody(streamed([600, 600]), 1000)).toBeNull();
  });
});
