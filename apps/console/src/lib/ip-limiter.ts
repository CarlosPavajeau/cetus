/**
 * A fixed-window counter per key, in memory, for calls that must not reach the database at scale. Bounded: at
 * `maxKeys` it drops expired windows, and if none expired it refuses new keys until one does (so a flood of
 * distinct IPs cannot grow it). Per process: with more replicas the effective limit multiplies (plan H7).
 */
export class WindowLimiter {
  private readonly windows = new Map<string, { start: number; count: number }>();

  constructor(
    private readonly max: number,
    private readonly windowMs: number,
    private readonly maxKeys = 10_000,
    private readonly now: () => number = Date.now,
  ) {}

  /** Counts one call for the key and says whether it is within the limit. */
  take(key: string): boolean {
    const now = this.now();
    const current = this.windows.get(key);
    if (current && now - current.start < this.windowMs) {
      current.count += 1;
      return current.count <= this.max;
    }
    if (!current && this.windows.size >= this.maxKeys) {
      this.dropExpired(now);
      if (this.windows.size >= this.maxKeys) {
        return false;
      }
    }
    this.windows.set(key, { start: now, count: 1 });
    return this.max >= 1;
  }

  private dropExpired(now: number) {
    for (const [key, window] of this.windows) {
      if (now - window.start >= this.windowMs) {
        this.windows.delete(key);
      }
    }
  }
}
