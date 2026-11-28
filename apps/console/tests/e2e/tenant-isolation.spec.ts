import { type } from "arktype";

import { type TestOrganization, createOrganization } from "../support/organization";
import { expect, test } from "./fixtures";

const tokenClaims = type({ org: "string | null" });

/** The organization the console's next token for the API names. */
async function tokenOrganization(organization: TestOrganization) {
  const [, payload = ""] = (await organization.token()).split(".");
  const claims: unknown = JSON.parse(Buffer.from(payload, "base64url").toString("utf8"));
  return tokenClaims.assert(claims).org;
}

test("a person cannot make an organization they do not belong to active, nor read it", async ({
  organization,
}) => {
  const other = await createOrganization("Ajena SAS");
  const ownId = await tokenOrganization(organization);
  const otherId = await tokenOrganization(other);

  const switched = await organization.authResponse("/organization/set-active", {
    organizationId: otherId,
  });
  expect(switched.status).toBe(403);
  // Better Auth also leaves the session with no active organization: the next token names none.
  expect(await tokenOrganization(organization)).toBeNull();

  await organization.auth("/organization/set-active", { organizationId: ownId });
  const read = await organization.authResponse(
    `/organization/get-full-organization?organizationId=${otherId}`,
  );
  expect(await read.text()).not.toContain(otherId);
  expect(await tokenOrganization(organization)).not.toBe(otherId);

  await organization.auth("/organization/set-active", { organizationId: ownId });
  expect(await tokenOrganization(organization)).toBe(ownId);

  const account = await organization.api("/console/account");
  const otherAccount = await other.api("/console/account");
  expect(account.status).toBe(200);
  const accountIds = type({ id: "string" });
  expect(accountIds.assert(await account.json()).id).not.toBe(
    accountIds.assert(await otherAccount.json()).id,
  );
});
