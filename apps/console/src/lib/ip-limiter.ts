/**
 * A fixed-window counter per key, in memory, for calls that must not reach the database at scale. Bounded: at
 * `maxKeys` it drops expired windows, and if none expired it refuses new keys until the earliest one does (so a
 * flood of distinct IPs cannot grow it, nor make every refusal scan the table). Per process: with more replicas
 * the effective limit multiplies (plan H7).
 */
export class WindowLimiter {
  private readonly windows = new Map<string, { start: number; count: number }>();
  /** While full: no window expires before this, so new keys are refused without scanning. */
  private nextSweepAt = 0;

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
      if (now < this.nextSweepAt) {
        return false;
      }
      this.dropExpired(now);
      if (this.windows.size >= this.maxKeys) {
        return false;
      }
    }
    this.windows.set(key, { start: now, count: 1 });
    return this.max >= 1;
  }

  private dropExpired(now: number) {
    let earliestStart = Number.POSITIVE_INFINITY;
    for (const [key, window] of this.windows) {
      if (now - window.start >= this.windowMs) {
        this.windows.delete(key);
      } else {
        earliestStart = Math.min(earliestStart, window.start);
      }
    }
    // An emptied table has nothing to wait for: the next time it fills, it sweeps again.
    this.nextSweepAt = Number.isFinite(earliestStart) ? earliestStart + this.windowMs : 0;
  }
}
