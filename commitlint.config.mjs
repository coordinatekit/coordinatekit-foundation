// The allowed commit scopes are the Gradle modules, read from settings.gradle each time commitlint loads, so
// adding or removing a module there changes the allowed scopes with no second list to keep in sync.
import { existsSync, readFileSync } from "node:fs";

const settingsUrl = new URL("settings.gradle", import.meta.url);
const settings = existsSync(settingsUrl)
  ? readFileSync(settingsUrl, "utf8")
  : "";
const modules = [...settings.matchAll(/^include\s+["']([^"']+)["']/gm)].map(
  (match) => match[1],
);

// gradle-release ends its commit messages with a full stop, which subject-full-stop rejects.
const releaseCommit = /^chore: (?:release|start) 'v[^']+'\.\s*$/;

// With no modules there is nothing a scope could name, so scopes are forbidden rather than left open: an
// empty scope-enum would allow every scope.
export default {
  extends: ["@commitlint/config-conventional"],
  ignores: [(message) => releaseCommit.test(message)],
  rules:
    modules.length > 0
      ? { "scope-enum": [2, "always", modules] }
      : { "scope-empty": [2, "always"] },
};
