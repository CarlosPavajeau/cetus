#!/usr/bin/env node
// Both SDKs share one version, written in each manifest and in each client's User-Agent.
//
//   node scripts/sdks-version.mjs 0.2.0           # write it
//   node scripts/sdks-version.mjs --check 0.2.0   # fail unless every file has it (the release workflow)

import { readFileSync, writeFileSync } from "node:fs";

const places = [
  ["sdks/typescript/package.json", /("version": ")([^"]+)(")/],
  ["sdks/typescript/src/index.ts", /(export const VERSION = ")([^"]+)(")/],
  ["sdks/python/pyproject.toml", /(^version = ")([^"]+)(")/m],
  ["sdks/python/cetus/_core.py", /(^__version__ = ")([^"]+)(")/m],
  ["sdks/python/uv.lock", /(name = "cetus-sdk"\nversion = ")([^"]+)(")/],
];

const check = process.argv[2] === "--check";
const version = process.argv[check ? 3 : 2];
// npm and PyPI write pre-releases differently (0.2.0-rc.1, 0.2.0rc1), so a shared version has none.
if (!/^\d+\.\d+\.\d+$/.test(version ?? "")) {
  throw new Error(`Expected a version like 0.2.0, got ${version}`);
}

for (const [file, pattern] of places) {
  const text = readFileSync(file, "utf8");
  const current = text.match(pattern)?.[2];
  if (!current) {
    throw new Error(`${file}: no version found`);
  }
  if (check && current !== version) {
    throw new Error(`${file} has version ${current}, not ${version}. Run 'mise run sdks-version ${version}'.`);
  }
  if (!check) {
    writeFileSync(file, text.replace(pattern, `$1${version}$3`));
  }
}
