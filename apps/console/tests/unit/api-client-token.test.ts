import { afterEach, beforeEach, describe, expect, it, vi } from "vite-plus/test";

const request = vi.hoisted(() => ({ current: new Request("https://cetus.test/a") }));
const getToken = vi.hoisted(() => vi.fn<() => Promise<{ token: string }>>());

vi.mock("@tanstack/react-start/server-only", () => ({}));
vi.mock("@tanstack/react-start/server", () => ({
  getRequest: () => request.current,
  getRequestHeaders: () => request.current.headers,
  getRequestIP: () => undefined,
}));
vi.mock("~/lib/auth/server", () => ({ auth: { api: { getToken } } }));
vi.mock("~/lib/env", () => ({ env: { CETUS_API_URL: "https://api.cetus.test" } }));

const fetchMock = vi.fn(
  async (_input: Request) =>
    new Response("{}", { status: 200, headers: { "Content-Type": "application/json" } }),
);

describe("the API client's token", () => {
  beforeEach(() => {
    vi.stubGlobal("fetch", fetchMock);
    fetchMock.mockClear();
    getToken.mockReset();
    request.current = new Request("https://cetus.test/a");
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("is minted once per incoming request, however many calls it makes", async () => {
    getToken.mockResolvedValueOnce({ token: "first" }).mockResolvedValueOnce({ token: "second" });
    const { api } = await import("~/lib/api/client");

    await Promise.all([api.get("/console/account"), api.get("/console/account")]);
    request.current = new Request("https://cetus.test/b");
    await api.get("/console/account");

    expect(getToken).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls.map(([sent]) => sent.headers.get("Authorization"))).toEqual([
      "Bearer first",
      "Bearer first",
      "Bearer second",
    ]);
  });

  it("is minted again after a failed mint in the same request", async () => {
    getToken
      .mockRejectedValueOnce(new Error("database down"))
      .mockResolvedValueOnce({ token: "retry" });
    const { api } = await import("~/lib/api/client");

    await expect(api.get("/console/account")).rejects.toThrow("database down");
    await api.get("/console/account");

    expect(getToken).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls.map(([sent]) => sent.headers.get("Authorization"))).toEqual([
      "Bearer retry",
    ]);
  });
});
