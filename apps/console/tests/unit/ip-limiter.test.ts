import { describe, expect, it } from "vite-plus/test";

import { WindowLimiter } from "~/lib/ip-limiter";

function clock(start = 0) {
  let time = start;
  return { now: () => time, advance: (ms: number) => (time += ms) };
}

describe("WindowLimiter", () => {
  it("allows the limit per key and window, then refuses until the window ends", () => {
    const time = clock();
    const limiter = new WindowLimiter(10, 60_000, 100, time.now);

    const answers = Array.from({ length: 11 }, () => limiter.take("203.0.113.7"));

    expect(answers.filter(Boolean)).toHaveLength(10);
    expect(answers.at(-1)).toBe(false);
    time.advance(59_999);
    expect(limiter.take("203.0.113.7")).toBe(false);
    time.advance(1);
    expect(limiter.take("203.0.113.7")).toBe(true);
  });

  it("counts each key on its own", () => {
    const limiter = new WindowLimiter(1, 60_000, 100, clock().now);

    expect(limiter.take("203.0.113.7")).toBe(true);
    expect(limiter.take("203.0.113.7")).toBe(false);
    expect(limiter.take("198.51.100.1")).toBe(true);
  });

  it("stays bounded: a full table refuses new keys until a window expires", () => {
    const time = clock();
    const limiter = new WindowLimiter(5, 60_000, 2, time.now);

    expect(limiter.take("a")).toBe(true);
    expect(limiter.take("b")).toBe(true);
    expect(limiter.take("c")).toBe(false);
    expect(limiter.take("a")).toBe(true);
    time.advance(60_000);
    expect(limiter.take("c")).toBe(true);
  });
});
