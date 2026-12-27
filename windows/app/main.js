// Voice Notes for Windows. Each note is a plain text file in Documents\Voice Notes (any editor opens it),
// a recording sits next to it with the same name, deleted notes go to Documents\Voice Notes\Deleted, and
// the Saved Notes Log lists every save, delete and restore. The window is in www/.
// Copyright (C) 2026 Joshua Hildebrand and Carol Weeks. GNU AGPL v3 or later.
"use strict";
const { app, BrowserWindow, Menu, ipcMain, shell, clipboard } = require("electron");
const path = require("path");
const fs = require("fs");
if (!app.requestSingleInstanceLock()) app.quit();
let win = null;
app.on("second-instance", () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
const DIR = () => path.join(app.getPath("documents"), "Voice Notes");
const DEL = () => path.join(DIR(), "Deleted");
const LOG = () => path.join(app.getPath("userData"), "saved-log.txt");
const inside = p => { const r = path.resolve(p); return r.startsWith(path.resolve(DIR()) + path.sep); };
const recOf = p => p.replace(/\.txt$/, ".webm");
function titleOf(t) { for (const l of String(t).split("\n")) { const s = l.trim(); if (s) return s.length > 60 ? s.slice(0, 60).trim() + "..." : s; } return "Empty note"; }
function logEvent(action, p, text) {
  fs.mkdirSync(path.dirname(LOG()), { recursive: true });
  fs.appendFileSync(LOG(), `${Date.now()}|${action}|${p}|${titleOf(text).replace(/\|/g, " ")}\n`);
}
function unique(dir, name) {
  let to = path.join(dir, name);
  for (let i = 2; fs.existsSync(to); i++) to = path.join(dir, name.replace(/\.txt$/, ` ${i}.txt`));
  return to;
}
ipcMain.handle("library", (_e, shelf) => {
  fs.mkdirSync(DEL(), { recursive: true });
  const dir = shelf === 2 ? DEL() : DIR();
  return fs.readdirSync(dir).filter(n => n.endsWith(".txt")).map(n => {
    const p = path.join(dir, n), text = fs.readFileSync(p, "utf8"), st = fs.statSync(p);
    return { path: p, text, title: titleOf(text), modified: st.mtimeMs, words: text.trim() ? text.trim().split(/\s+/).length : 0, recording: fs.existsSync(recOf(p)) };
  }).filter(n => shelf !== 1 || n.recording);
});
ipcMain.handle("read", (_e, p) => inside(p) ? fs.readFileSync(p, "utf8") : "");
ipcMain.handle("new-path", () => {
  fs.mkdirSync(DEL(), { recursive: true });
  const d = new Date(), z = n => String(n).padStart(2, "0");
  return unique(DIR(), `Note ${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())} ${z(d.getHours())}.${z(d.getMinutes())}.${z(d.getSeconds())}.txt`);
});
ipcMain.handle("write", (_e, p, text, first) => {
  if (!inside(p)) throw new Error("not a note");
  fs.writeFileSync(p + ".tmp", text); fs.renameSync(p + ".tmp", p);
  logEvent(first ? "Saved new" : "Saved", p, text);
  return true;
});
ipcMain.handle("delete", (_e, p) => {
  if (!inside(p)) return "";
  const text = fs.readFileSync(p, "utf8"), to = unique(DEL(), path.basename(p));
  fs.renameSync(p, to); if (fs.existsSync(recOf(p))) fs.renameSync(recOf(p), recOf(to));
  logEvent("Deleted", to, text); return to;
});
ipcMain.handle("restore", (_e, p) => {
  if (!inside(p)) return "";
  const to = unique(DIR(), path.basename(p));
  fs.renameSync(p, to); if (fs.existsSync(recOf(p))) fs.renameSync(recOf(p), recOf(to));
  logEvent("Restored", to, fs.readFileSync(to, "utf8")); return to;
});
ipcMain.handle("save-recording", (_e, p, bytes) => { if (inside(p)) fs.writeFileSync(recOf(p), Buffer.from(bytes)); return true; });
ipcMain.handle("recording-url", (_e, p) => inside(p) && fs.existsSync(recOf(p)) ? "file:///" + recOf(p).replace(/\\/g, "/") : "");
ipcMain.handle("log", () => {
  try { return fs.readFileSync(LOG(), "utf8").split("\n").filter(Boolean).map(l => l.split("|")).filter(p => p.length >= 4).reverse(); }
  catch (e) { return []; }
});
ipcMain.handle("clear-log", () => { try { fs.unlinkSync(LOG()); } catch (e) { } return true; });
ipcMain.handle("exists", (_e, p) => inside(p) && fs.existsSync(p));
ipcMain.on("folder", e => { e.returnValue = DIR(); });
ipcMain.on("open-folder", () => shell.openPath(DIR()));
ipcMain.on("copy", (_e, t) => clipboard.writeText(String(t)));
ipcMain.on("reader", e => { e.returnValue = app.accessibilitySupportEnabled; });
app.whenReady().then(() => {
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    { label: "&File", submenu: [
      { label: "&New note", accelerator: "Control+N", click: () => win.webContents.send("cmd", "new") },
      { label: "&Save now", accelerator: "Control+S", click: () => win.webContents.send("cmd", "save") },
      { label: "Note &Library", accelerator: "Control+Shift+L", click: () => win.webContents.send("cmd", "library") },
      { label: "Saved Notes &Log", accelerator: "Control+Shift+V", click: () => win.webContents.send("cmd", "log") },
      { label: "Open the notes &folder", click: () => shell.openPath(DIR()) },
      { type: "separator" }, { role: "quit", label: "E&xit" }] },
    { role: "editMenu" },
    { label: "&Note", submenu: [
      { label: "&Dictate (Windows voice typing)", accelerator: "Control+D", click: () => win.webContents.send("cmd", "dictate") },
      { label: "&Read aloud", accelerator: "Control+R", click: () => win.webContents.send("cmd", "read") },
      { label: "Re&cord", accelerator: "Control+Shift+R", click: () => win.webContents.send("cmd", "record") },
      { label: "&Play recording", accelerator: "Control+P", click: () => win.webContents.send("cmd", "play") },
      { label: "&Newer note", accelerator: "Control+PageUp", click: () => win.webContents.send("cmd", "newer") },
      { label: "&Older note", accelerator: "Control+PageDown", click: () => win.webContents.send("cmd", "older") },
      { label: "Copy the whole note", accelerator: "Control+Shift+C", click: () => win.webContents.send("cmd", "copy") },
      { label: "&Delete this note", click: () => win.webContents.send("cmd", "delete") }] },
    { label: "&Help", submenu: [{ label: "&Help", accelerator: "F1", click: () => win.webContents.send("cmd", "help") }] }
  ]));
  win = new BrowserWindow({ width: 1000, height: 820, title: "Voice Notes", icon: path.join(__dirname, "icon.ico"),
    webPreferences: { preload: path.join(__dirname, "preload.js"), sandbox: true, contextIsolation: true, nodeIntegration: false } });
  win.webContents.session.setPermissionRequestHandler((_w, perm, done) => done(perm === "media"));
  win.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
  win.webContents.on("will-navigate", e => e.preventDefault());
  win.loadFile(path.join(__dirname, "www", "index.html"));
});
app.on("window-all-closed", () => app.quit());
