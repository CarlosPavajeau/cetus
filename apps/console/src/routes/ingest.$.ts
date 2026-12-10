import { createFileRoute } from "@tanstack/react-router";

import { ingestMaxBody, ingestPathAllowed, readCappedBody } from "~/features/marketing/ingest";

const posthogHost = "https://us.i.posthog.com";
const posthogAssetsHost = "https://us-assets.i.posthog.com";

/**
 * PostHog through the console's own domain, so content blockers that drop *.posthog.com do not skew the funnel.
 * The visitor's IP goes along for PostHog's geolocation and its cookieless hash; cookies never do. Only the SDK's
 * paths, and bodies up to 1 MB, so the proxy cannot be used to spend bandwidth or reach the rest of PostHog.
 */
async function forward({ request, params }: { request: Request; params: { _splat?: string } }) {
  const path = params._splat ?? "";
  if (!ingestPathAllowed(path)) {
    return new Response(null, { status: 404 });
  }
  let body: ArrayBuffer | undefined;
  if (request.method !== "GET" && request.method !== "HEAD") {
    const read = await readCappedBody(request, ingestMaxBody);
    if (read === null) {
      return new Response(null, { status: 413 });
    }
    body = read;
  }
  const host = path.startsWith("static/") ? posthogAssetsHost : posthogHost;
  const url = new URL(request.url);
  const headers = new Headers();
  for (const name of ["content-type", "content-encoding", "user-agent", "accept"]) {
    const value = request.headers.get(name);
    if (value !== null) {
      headers.set(name, value);
    }
  }
  const ip = request.headers.get("cf-connecting-ip");
  if (ip !== null) {
    headers.set("x-forwarded-for", ip);
  }
  const upstream = await fetch(`${host}/${path}${url.search}`, {
    method: request.method,
    headers,
    body,
  });
  const responseHeaders = new Headers();
  for (const name of ["content-type", "cache-control"]) {
    const value = upstream.headers.get(name);
    if (value !== null) {
      responseHeaders.set(name, value);
    }
  }
  return new Response(upstream.body, { status: upstream.status, headers: responseHeaders });
}

export const Route = createFileRoute("/ingest/$")({
  server: {
    handlers: { GET: forward, POST: forward },
  },
});
