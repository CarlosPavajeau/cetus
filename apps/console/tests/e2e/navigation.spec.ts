import { expect, open, test } from "./fixtures";

test("on a phone the sidebar closes once a link opens another page", async ({
  page,
  organization: _,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await open(page, "/overview");

  await page.getByRole("main").getByRole("button", { name: "Mostrar u ocultar menú" }).click();
  const sidebar = page.getByRole("dialog", { name: "Navegación" });
  await expect(sidebar).toBeVisible();

  await sidebar.getByRole("link", { name: "Documentos" }).click();
  await expect(page).toHaveURL(/\/documents$/);
  await expect(sidebar).toBeHidden();
});

test("the sidebar stays collapsed to icons after a reload", async ({ page, organization: _ }) => {
  await open(page, "/overview");
  const sidebar = page.locator("[data-slot=sidebar][data-state]");
  await expect(sidebar).toHaveAttribute("data-state", "expanded");

  await page.getByRole("main").getByRole("button", { name: "Mostrar u ocultar menú" }).click();
  await expect(sidebar).toHaveAttribute("data-collapsible", "icon");

  await open(page, "/documents");
  await expect(sidebar).toHaveAttribute("data-state", "collapsed");
  await expect(
    page.getByLabel("Principal").getByRole("link", { name: "Documentos" }),
  ).toHaveAttribute("data-active");
});

test("on a short window the collapsed sidebar scrolls to its last links", async ({
  page,
  organization: _,
}) => {
  await page.setViewportSize({ width: 1280, height: 500 });
  await open(page, "/overview");
  await page.getByRole("main").getByRole("button", { name: "Mostrar u ocultar menú" }).click();
  await expect(page.locator("[data-slot=sidebar][data-state]")).toHaveAttribute(
    "data-state",
    "collapsed",
  );

  const navigation = page.getByRole("navigation", { name: "Principal" });
  await navigation.hover();
  await page.mouse.wheel(0, 1000);
  await expect(navigation.getByRole("link", { name: "Seguridad" })).toBeInViewport({ ratio: 1 });
});

test("the settings pages sit under the organization group", async ({ page, organization: _ }) => {
  await open(page, "/settings/members");
  await expect(page.getByRole("navigation", { name: "Principal" })).toBeVisible();

  await expect(page.getByRole("navigation", { name: "breadcrumb" })).toContainText("Organización");
  await expect(page.getByRole("button", { name: /Pruebas SAS/ })).toBeVisible();
});

test("security sits under the person's account, named once in the breadcrumb", async ({
  page,
  organization: _,
}) => {
  await open(page, "/settings/security");
  const breadcrumb = page.getByRole("navigation", { name: "breadcrumb" });
  await expect(breadcrumb).toHaveText(/^Tu cuenta\s*\/\s*Seguridad$/);
  await expect(page.getByText("Aplica en todas tus organizaciones.")).toBeVisible();
});

test("the theme switch keeps the dark theme after a reload", async ({ page, organization: _ }) => {
  await page.emulateMedia({ colorScheme: "light" });
  await open(page, "/overview");
  const html = page.locator("html");
  await expect(html).not.toHaveClass(/dark/);

  const dark = page.getByRole("group", { name: "Tema" }).getByRole("button", { name: "Oscuro" });
  await dark.click();
  await expect(html).toHaveClass(/dark/);
  await expect(dark).toHaveAttribute("aria-pressed", "true");

  await page.reload();
  await expect(html).toHaveClass(/dark/);
});

test("on a narrow phone the header fits and the theme switch moves to the sidebar", async ({
  page,
  organization: _,
}) => {
  await page.setViewportSize({ width: 320, height: 700 });
  await open(page, "/overview");
  const scrollX = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  );
  expect(scrollX).toBe(0);

  await page.getByRole("main").getByRole("button", { name: "Mostrar u ocultar menú" }).click();
  const sidebar = page.getByRole("dialog", { name: "Navegación" });
  await sidebar
    .getByRole("group", { name: "Tema" })
    .getByRole("button", { name: "Oscuro" })
    .click();
  await expect(page.locator("html")).toHaveClass(/dark/);
});

test("a full load brings the shell's data with the page, without asking the server again", async ({
  page,
  organization: _,
}) => {
  const calls: string[] = [];
  page.on("request", (request) => {
    if (request.url().includes("/_serverFn/")) {
      calls.push(request.url());
    }
  });
  await open(page, "/overview");

  await expect(page.getByLabel("Principal").getByRole("link", { name: "Resumen" })).toBeVisible();
  await expect(page.getByText("Pruebas SAS").first()).toBeVisible();
  expect(calls).toEqual([]);
});

test("the catalog link opens its first tab directly and stays marked on the other", async ({
  page,
  organization: _,
}) => {
  await open(page, "/overview");
  const catalog = page.getByLabel("Principal").getByRole("link", { name: "Catálogo" });
  await expect(catalog).toHaveAttribute("href", "/catalog/customers");

  await open(page, "/catalog/products");
  await expect(catalog).toHaveAttribute("data-active");
});
