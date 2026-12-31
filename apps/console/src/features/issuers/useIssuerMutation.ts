import { type MutationFunction, useMutation, useQueryClient } from "@tanstack/react-query";

import { auditLogKey } from "~/features/audit-log/queries";

/** A change to an issuer's setup: refreshes the issuers and the activity it is recorded in. */
export function useIssuerMutation<TData, TVariables>(
  mutationFn: MutationFunction<TData, TVariables>,
) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: ["issuers"] }),
        queryClient.invalidateQueries({ queryKey: auditLogKey }),
      ]),
  });
}
