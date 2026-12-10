import { type } from "arktype";

import { captchaSolved } from "../support/captcha";
import { emailsTo, latestEmailTo, linkTo } from "../support/outbox";
import { consoleUrl } from "../support/stack";
import { expect, open, test } from "./fixtures";

test("signing up asks to confirm the address until its link is opened", async ({ page }) => {
  const id = crypto.randomUUID().slice(0, 8);
  const email = `e2e-registro-${id}@cetus.test`;
  const password = `clave-${id}-segura`;
  await open(page, "/sign-up");
  await page.getByLabel("Nombre completo").fill("Persona de pruebas");
  await page.getByLabel("Correo electrónico").fill(email);
  await page.getByLabel("Contraseña", { exact: true }).fill(password);
  await page.getByLabel("Confirmar contraseña").fill(password);
  await page.getByRole("checkbox", { name: /Acepto los términos/ }).check();
  await captchaSolved(page);
  await page.getByRole("button", { name: "Crear cuenta" }).click();
  await page.waitForURL("**/overview");

  const banner = page.getByRole("complementary", { name: "Correo sin confirmar" });
  await expect(banner).toContainText(email);
  const confirmation = await latestEmailTo(email);
  expect(confirmation.subject).toBe("Confirma tu correo en Cetus");

  await banner.getByRole("button", { name: "Reenviar" }).click();
  await expect(banner).toContainText(`Te enviamos el enlace a ${email}`);
  await expect(banner.getByRole("button", { name: "Reenviar" })).toBeDisabled();

  await open(page, linkTo(await latestEmailTo(email), "/api/auth/verify-email"));
  await expect(page).toHaveURL(/\/overview$/);
  await expect(banner).toBeHidden();
});

test("nobody signed out can ask for a confirmation email", async ({ organization }) => {
  const response = await fetch(`${consoleUrl}/api/auth/send-verification-email`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Origin: consoleUrl },
    body: JSON.stringify({ email: organization.email }),
  });

  expect(response.status).toBe(401);
  expect(type({ code: "string" }).assert(await response.json()).code).toBe("SIGN_IN_REQUIRED");
  await expect(latestEmailTo(organization.email, 4)).rejects.toThrow("No email to");
});

test("an address gets three confirmation emails an hour, and the fourth request answers the same", async ({
  organization,
}) => {
  // At once, from four IPs: the count is atomic, so exactly three go out.
  const responses = await Promise.all(
    [21, 22, 23, 24].map((octet) =>
      organization.authResponse(
        "/send-verification-email",
        { email: organization.email, callbackURL: "/overview" },
        { "cf-connecting-ip": `10.78.${octet}.${Math.floor(Math.random() * 250) + 1}` },
      ),
    ),
  );
  for (const response of responses) {
    expect(response.status).toBe(200);
  }
  expect(await Promise.all(responses.map((response) => response.json()))).toEqual(
    Array.from({ length: 4 }, () => ({ status: true })),
  );

  await expect.poll(async () => (await emailsTo(organization.email)).length).toBe(3);
  await new Promise((resolve) => setTimeout(resolve, 2_000));
  expect(await emailsTo(organization.email)).toHaveLength(3);
});
