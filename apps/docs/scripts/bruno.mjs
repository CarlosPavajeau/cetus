// Builds the Bruno collection that the docs site offers for download, from the Postman collection that
// scripts/postman.mjs writes first: same folders, auth, variables and the script that keeps each new id. Generated
// on every build, never edited by hand: public/cetus.bruno_collection.json is git-ignored.

import { readFileSync, writeFileSync } from "node:fs";

import { postmanToBruno } from "@usebruno/converters";

const source = new URL("../public/cetus.postman_collection.json", import.meta.url);
const target = new URL("../public/cetus.bruno_collection.json", import.meta.url);

const { collection, issues, scriptTranslationReport } = await postmanToBruno(
    JSON.parse(readFileSync(source, "utf8")),
);
if (issues.length > 0 || !scriptTranslationReport.fullyTranslated) {
    throw new Error(
        `The Postman collection did not convert cleanly: ${JSON.stringify({ issues, scriptTranslationReport })}`,
    );
}

// The converter reads the Postman URL {{baseUrl}}/v1/… as a host and puts http:// before it.
let requests = 0;
for (const folder of collection.items) {
    for (const item of folder.items) {
        requests++;
        if (!item.request.url.startsWith("http://{{baseUrl}}/")) {
            throw new Error(`Unexpected URL ${item.request.url} in ${item.name}`);
        }
        item.request.url = item.request.url.replace("http://{{baseUrl}}", "{{baseUrl}}");
    }
}

writeFileSync(target, `${JSON.stringify(collection, null, 2)}\n`);
console.log(`${target.pathname}: ${requests} requests`);
