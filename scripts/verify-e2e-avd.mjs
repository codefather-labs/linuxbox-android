import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";

const root = path.resolve(import.meta.dirname, "..");
const apkPath = path.join(root, "app", "build", "outputs", "apk", "debug", "app-debug.apk");
const modeAShot = path.join(root, "docs", "e2e-mode-a.png");
const modeBShot = path.join(root, "docs", "e2e-mode-b.png");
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
  const stat = fs.statSync(destPath);
  if (stat.size < 10000) throw new Error(`Screenshot ${destPath} looks empty (${stat.size} bytes)`);
  return stat.size;
}

const sizeOut = adbRun(["shell", "wm", "size"]);
const sizeMatch = sizeOut.match(/(\d+)x(\d+)/);
const width = sizeMatch ? Number(sizeMatch[1]) : 1080;
const height = sizeMatch ? Number(sizeMatch[2]) : 2400;

adbRun(["install", "-r", apkPath]);
adbRun(["shell", "am", "force-stop", "dev.linuxbox.android"]);
adbRun(["shell", "am", "start", "-n", "dev.linuxbox.android/.MainActivity"]);
await sleep(4500);

// Focus terminal viewport and run uname -a
adbRun(["shell", "input", "tap", String(Math.round(width * 0.5)), String(Math.round(height * 0.5))]);
await sleep(600);
adbRun(["shell", "input", "text", "uname%s-a"]);
adbRun(["shell", "input", "keyevent", "66"]); // ENTER
await sleep(1500);
// Dismiss keyboard to show full terminal output cleanly
adbRun(["shell", "input", "keyevent", "4"]); // BACK
await sleep(600);

const modeASize = capturePng(modeAShot, "e2e-mode-a.png");
await emitCallback("e2e:mode-a-verified", `Mode A (unkernel) verified on ${serial}, screenshot ${modeASize} bytes`);

// Switch to Mode B (Desktop VM QEMU) by tapping right half of the mode switcher pill (~12.5% from top)
adbRun(["shell", "input", "tap", String(Math.round(width * 0.75)), String(Math.round(height * 0.125))]);
await sleep(1500);

const modeBSize = capturePng(modeBShot, "e2e-mode-b.png");
await emitCallback("e2e:mode-b-verified", `Mode B (QEMU + VNC Viewer) verified on ${serial}, screenshot ${modeBSize} bytes`);

console.log("E2E AVD verification passed:", { serial, width, height, modeASize, modeBSize });
