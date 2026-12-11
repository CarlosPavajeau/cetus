import { infiniteQueryOptions } from "@tanstack/react-query";

import type { Environment } from "~/lib/api/types";

import { listExports } from "./server";

export const exportsKey = ["exports"] as const;

const pollMs = 5000;

/** Polled while an export is being built, so its downloads appear without reloading. */
export function exportsQuery(environment: Environment) {
  return infiniteQueryOptions({
    queryKey: [...exportsKey, "list", environment],
    queryFn: ({ pageParam }) => listExports({ data: { environment, before: pageParam } }),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.nextCursor ?? undefined,
    refetchInterval: (query) =>
      query.state.data?.pages.some((page) => page.items.some((each) => each.status === "PENDING"))
        ? pollMs
        : false,
  });
}
