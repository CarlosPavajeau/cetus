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
  const idOwn = await tokenOrganization(organization);
  const idOther = await tokenOrganization(other);

  const switched = await organization.authResponse("/organization/set-active", {
    organizationId: idOther,
  });
  expect(switched.status).toBe(403);
  // Better Auth also leaves the session with no active organization: the next token names none.
  expect(await tokenOrganization(organization)).toBeNull();

  await organization.auth("/organization/set-active", { organizationId: idOwn });
  const read = await organization.authResponse(
    `/organization/get-full-organization?organizationId=${idOther}`,
  );
  expect(read.status).toBe(403);
  expect(await read.text()).not.toContain(idOther);
  expect(await tokenOrganization(organization)).not.toBe(idOther);

  await organization.auth("/organization/set-active", { organizationId: idOwn });
  expect(await tokenOrganization(organization)).toBe(idOwn);

  const account = await organization.api("/console/account");
  const accountOther = await other.api("/console/account");
  expect(account.status).toBe(200);
  const accountIds = type({ id: "string" });
  expect(accountIds.assert(await account.json()).id).not.toBe(
    accountIds.assert(await accountOther.json()).id,
  );
});
