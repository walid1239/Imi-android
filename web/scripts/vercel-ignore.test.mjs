import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import test from "node:test";

const script = fileURLToPath(new URL("./vercel-ignore.sh", import.meta.url));

function run(branch, environment = "preview") {
  return spawnSync("bash", [script], {
    encoding: "utf8",
    env: { ...process.env, VERCEL_GIT_COMMIT_REF: branch, VERCEL_ENV: environment }
  });
}

test("lab/ai-studio is allowed to build Preview", () => {
  const result = run("lab/ai-studio");
  assert.equal(result.status, 1);
  assert.match(result.stdout, /Allowed IMI Preview source branch: lab\/ai-studio/);
});

test("readiness audit branch is allowed to build Preview", () => {
  const result = run("lab/imi-readiness-final-v13");
  assert.equal(result.status, 1);
  assert.match(result.stdout, /Allowed IMI Preview source branch: lab\/imi-readiness-final-v13/);
});

test("non-allowlisted branch is skipped", () => {
  const result = run("experiment/not-allowed");
  assert.equal(result.status, 0);
  assert.match(result.stdout, /Skipping IMI deployment for non-allowlisted branch/);
});

test("Production is skipped even for an allowlisted branch", () => {
  const result = run("lab/ai-studio", "production");
  assert.equal(result.status, 0);
  assert.match(result.stdout, /Skipping Production deployment/);
});
