import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";

const root = path.resolve(import.meta.dirname, "..");
const webDistIndex = path.join(root, "web-runtime", "dist", "index.html");
const syncedAssetIndex = path.join(root, "app", "src", "main", "assets", "web-runtime", "index.html");
const apkPath = path.join(root, "app", "build", "outputs", "apk", "debug", "app-debug.apk");
const callbackUrl = process.env.MULTITOOL_CALLBACK_URL;

async function emitCallback(label, text) {
  if (!callbackUrl) return;
  const res = await fetch(callbackUrl, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      uuid: crypto.randomUUID(),
      type: "notification",
      label,
      text
    })
  });
  if (!res.ok) {
    throw new Error(`Callback ${label} failed: ${res.status}`);
  }
}

if (!fs.existsSync(webDistIndex)) {
  throw new Error(`Missing web-runtime dist index: ${webDistIndex}`);
}
await emitCallback("scaffold:web-build", `Verified web-runtime dist bundle at ${webDistIndex}`);

if (!fs.existsSync(syncedAssetIndex)) {
  throw new Error(`Missing synced Android asset: ${syncedAssetIndex}`);
}
if (!fs.existsSync(apkPath)) {
  throw new Error(`Missing debug APK: ${apkPath}`);
}

const jarOutput = execFileSync("jar", ["tf", apkPath], { encoding: "utf8" });
if (!jarOutput.includes("assets/web-runtime/index.html")) {
  throw new Error("Debug APK does not contain assets/web-runtime/index.html");
}

await emitCallback("scaffold:apk-build", `Verified debug APK (${fs.statSync(apkPath).size} bytes) with assets/web-runtime/index.html`);
console.log("Scaffold verification passed:", { webDistIndex, syncedAssetIndex, apkPath });
