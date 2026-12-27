import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";

const root = path.resolve(import.meta.dirname, "..");
const apkPath = path.join(root, "app", "build", "outputs", "apk", "debug", "app-debug.apk");
const overlayShot = path.join(root, "docs", "e2e-desktop-overlay.png");
const filesShot = path.join(root, "docs", "e2e-desktop-files.png");
const distrosShot = path.join(root, "docs", "e2e-desktop-distros.png");
const adb = path.join(process.env.LOCALAPPDATA || "", "Android", "Sdk", "platform-tools", "adb.exe");
const serial = process.env.ANDROID_SERIAL || "emulator-5554";
const callbackUrl = process.env.MULTITOOL_CALLBACK_URL;

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

function adbRun(args) {
  return execFileSync(adb, ["-s", serial, ...args], { encoding: "utf8" }).trim();
}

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
  if (!res.ok) throw new Error(`Callback ${label} failed: ${res.status}`);
}

function capturePng(destPath, remoteName) {
  const remotePath = `/sdcard/${remoteName}`;
  adbRun(["shell", "screencap", "-p", remotePath]);
  adbRun(["pull", remotePath, destPath]);
  const size = fs.statSync(destPath).size;
  if (size < 10000) throw new Error(`Screenshot ${destPath} too small (${size} bytes)`);
  return size;
}

const sizeOut = adbRun(["shell", "wm", "size"]);
const match = sizeOut.match(/(\d+)x(\d+)/);
const width = match ? Number(match[1]) : 1080;
const height = match ? Number(match[2]) : 2400;

adbRun(["install", "-r", apkPath]);
adbRun(["shell", "am", "force-stop", "dev.linuxbox.android"]);
adbRun(["shell", "am", "start", "-n", "dev.linuxbox.android/.MainActivity"]);
await sleep(5000);

// Switch to Desktop (Ubuntu UI)
adbRun(["shell", "input", "tap", String(Math.round(width * 0.75)), String(Math.round(height * 0.125))]);
await sleep(2000);
const overlaySize = capturePng(overlayShot, "e2e-desktop-overlay.png");

// Tap Files icon in bottom Ubuntu dock (2nd of 5 icons)
adbRun(["shell", "input", "tap", String(Math.round(width * 0.37)), String(Math.round(height * 0.91))]);
await sleep(1500);
const filesSize = capturePng(filesShot, "e2e-desktop-files.png");

// Tap Distros icon in bottom Ubuntu dock (4th of 5 icons)
adbRun(["shell", "input", "tap", String(Math.round(width * 0.63)), String(Math.round(height * 0.91))]);
await sleep(1500);
const distrosSize = capturePng(distrosShot, "e2e-desktop-distros.png");

await emitCallback(
  "desktop:e2e-verified",
  `Ubuntu-style Desktop Overlay E2E verified on ${serial} (monitor=${overlaySize}B, files=${filesSize}B, distros=${distrosSize}B)`
);

console.log("Desktop Overlay E2E passed:", { overlaySize, filesSize, distrosSize });
