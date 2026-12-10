import { type } from "arktype";

import { captchaHeaders, captchaSolved } from "../support/captcha";
import { emailsTo, latestEmailTo, linkUnder } from "../support/outbox";
import { consoleUrl } from "../support/stack";
import { expect, open, test } from "./fixtures";

const sessionUser = type({ user: { emailVerified: "boolean" } });

test("a forgotten password is changed from the emailed link, which works once", async ({
  page,
  browser,
  organization,
}) => {
  const visitor = await browser.newPage();
  await open(visitor, "/sign-in");
  await expect(visitor.getByRole("link", { name: "¿Olvidaste tu contraseña?" })).toHaveAttribute(
    "href",
    "/forgot-password",
  );
  await open(visitor, "/forgot-password");
  await visitor.getByLabel("Correo electrónico").fill(organization.email);
  await captchaSolved(visitor);
  await visitor.getByRole("button", { name: "Enviar enlace" }).click();
  await expect(visitor.getByText(`Si hay una cuenta con ${organization.email}`)).toBeVisible();

  const email = await latestEmailTo(organization.email);
  expect(email.subject).toBe("Recupera tu contraseña de Cetus");
  const link = linkUnder(email, "/api/auth/reset-password/");
  await open(visitor, link);
  await visitor.waitForURL("**/reset-password?token=*");

  const password = `nueva-${crypto.randomUUID().slice(0, 8)}-clave`;
  await visitor.getByLabel("Contraseña nueva").fill(password);
  await visitor.getByLabel("Confirmar contraseña").fill(password);
  await visitor.getByRole("button", { name: "Cambiar contraseña" }).click();
  await visitor.waitForURL("**/sign-in?reset=true");
  await expect(visitor.getByText("Contraseña cambiada")).toBeVisible();

  const notice = await latestEmailTo(organization.email);
  expect(notice.subject).toBe("Tu contraseña de Cetus cambió");

  // The session opened before the reset is closed.
  await open(page, "/overview");
  await expect(page).toHaveURL(/\/sign-in$/);

  await visitor.getByLabel("Correo electrónico").fill(organization.email);
  await visitor.getByRole("textbox", { name: "Contraseña" }).fill(organization.password);
  await captchaSolved(visitor);
  await visitor.getByRole("button", { name: "Iniciar sesión" }).click();
  await expect(visitor.getByText("El correo o la contraseña no coinciden")).toBeVisible();
  await visitor.getByRole("textbox", { name: "Contraseña" }).fill(password);
  await captchaSolved(visitor);
  await visitor.getByRole("button", { name: "Iniciar sesión" }).click();
  await visitor.waitForURL("**/overview");
  // Following the emailed link confirmed the address.
  const session = await visitor.request.get("/api/auth/get-session");
  expect(sessionUser.assert(await session.json()).user.emailVerified).toBe(true);

  await open(visitor, link);
  await expect(visitor.getByText("El enlace venció o ya se usó")).toBeVisible();
  await visitor.close();
});

test("an address without an account gets the same answer and no email", async ({ page }) => {
  const address = `e2e-nadie-${crypto.randomUUID().slice(0, 8)}@cetus.test`;
  await open(page, "/forgot-password");
  await page.getByLabel("Correo electrónico").fill(address);
  await captchaSolved(page);
  await page.getByRole("button", { name: "Enviar enlace" }).click();
  await expect(page.getByText(`Si hay una cuenta con ${address}`)).toBeVisible();
  await page.getByRole("button", { name: "Usar otro correo" }).click();
  await expect(page.getByLabel("Correo electrónico")).toHaveValue(address);
  await expect(latestEmailTo(address, 4)).rejects.toThrow(`No email to ${address}`);
});

test("the reset page tells a missing link from a dead one", async ({ page }) => {
  await open(page, "/reset-password");
  await expect(page.getByRole("heading", { name: "Abre el enlace del correo" })).toBeVisible();

  await open(page, `/reset-password?token=${crypto.randomUUID().replaceAll("-", "")}`);
  await expect(page.getByRole("heading", { name: "Enlace no válido" })).toBeVisible();
  await expect(page.getByLabel("Contraseña nueva")).toHaveCount(0);
});

test("an address gets three reset emails an hour, whatever the IP, and the fourth request answers the same", async ({
  organization,
}) => {
  // At once, from four IPs: the count is atomic, so exactly three go out.
  const answers = await Promise.all(
    [11, 12, 13, 14].map(async (octet) => {
      const response = await fetch(`${consoleUrl}/api/auth/request-password-reset`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Origin: consoleUrl,
          "cf-connecting-ip": `10.77.${octet}.${Math.floor(Math.random() * 250) + 1}`,
          ...captchaHeaders,
        },
        body: JSON.stringify({ email: organization.email, redirectTo: "/reset-password" }),
      });
      expect(response.status).toBe(200);
      const answer: unknown = await response.json();
      return answer;
    }),
  );

  expect(new Set(answers.map((answer) => JSON.stringify(answer))).size).toBe(1);
  await expect.poll(async () => (await emailsTo(organization.email)).length).toBe(3);
  // The fourth one, if it went, would have arrived by now.
  await new Promise((resolve) => setTimeout(resolve, 2_000));
  expect(await emailsTo(organization.email)).toHaveLength(3);
});

test("past ten link checks a minute from one IP, the email link asks to wait instead of reading the database", async ({
  page,
}) => {
  const ip = `10.79.${Math.floor(Math.random() * 250) + 1}.${Math.floor(Math.random() * 250) + 1}`;
  const check = () =>
    fetch(
      `${consoleUrl}/api/auth/reset-password/${crypto.randomUUID().replaceAll("-", "")}?callbackURL=%2Freset-password`,
      { redirect: "manual", headers: { "cf-connecting-ip": ip } },
    );
  // One after another: each one counts against the same bucket, whatever its token.
  const locations: (string | null)[] = [];
  for (let attempt = 0; attempt < 11; attempt += 1) {
    // oxlint-disable-next-line no-await-in-loop -- the order is the point
    locations.push((await check()).headers.get("location"));
  }

  expect(
    locations.slice(0, 10).every((location) => location?.includes("error=INVALID_TOKEN")),
  ).toBe(true);
  expect(locations[10]).toContain("/reset-password?error=THROTTLED");
  await open(page, "/reset-password?error=THROTTLED");
  await expect(page.getByRole("heading", { name: "Espera un momento" })).toBeVisible();
});
