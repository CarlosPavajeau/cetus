import { fileURLToPath } from "node:url";

import { defineConfig } from "vite-plus";

// The oracle files only: the unit and integration suites keep their own config (vitest.config.ts).
export default defineConfig({
  resolve: { alias: { "~": fileURLToPath(new URL("./src", import.meta.url)) } },
  test: { include: ["tests/oracles/**/*.oracle.test.ts"], environment: "node" },
});
