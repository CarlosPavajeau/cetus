import { describe, expect, it } from "vite-plus/test";

import { scrubLinks } from "../../sentry-scrub.mjs";

describe("scrubLinks", () => {
  it.each([
    [
      "https://cetus.cantte.com/avisame/abcDEF_123-xyz",
      "https://cetus.cantte.com/avisame/[Filtered]",
    ],
    [
      "GET /console/public/lead-confirmations/abcDEF_123",
      "GET /console/public/lead-confirmations/[Filtered]",
    ],
    [
      "https://cetus.cantte.com/contact-verification/abc?x=1",
      "https://cetus.cantte.com/contact-verification/[Filtered]?x=1",
    ],
  ])("hides the token in %s", (url, scrubbed) => {
    expect(scrubLinks({ url })).toEqual({ url: scrubbed });
  });
});
