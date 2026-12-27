// Voice Notes for Windows: the window. Notes save by themselves; Read aloud uses a Windows voice; dictation is
// Windows voice typing (Windows+H) into the note box.
// Copyright (C) 2026 Joshua Hildebrand and Carol Weeks. GNU AGPL v3 or later.
"use strict";
const $ = id => document.getElementById(id);
const N = window.NotesApp;
let current = null, saved = "", recorder = null, chunks = [], player = null, timer = null;

let flip = false;
function say(t) {
  flip = !flip;
  $("status").textContent = t + (flip ? " " : "");
  if (!N.isScreenReaderOn()) { speechSynthesis.cancel(); speechSynthesis.speak(new SpeechSynthesisUtterance(t)); }
}
function titleOf(t) { for (const l of t.split("\n")) { const s = l.trim(); if (s) return s.length > 60 ? s.slice(0, 60).trim() + "..." : s; } return "Empty note"; }
function friendly(ms) {
  const d = (Date.now() - ms) / 1000, dt = new Date(ms), now = new Date();
  const hm = dt.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  if (d < 60) return "just now";
  if (d < 3600) return Math.floor(d / 60) + (Math.floor(d / 60) === 1 ? " minute ago" : " minutes ago");
  if (dt.toDateString() === now.toDateString()) return "today at " + hm;
  if (dt.toDateString() === new Date(Date.now() - 864e5).toDateString()) return "yesterday at " + hm;
  return dt.toLocaleDateString([], { year: "numeric", month: "long", day: "numeric" }) + " at " + hm;
}
function show(page) {
  for (const p of ["note-page", "library-page", "log-page", "help-page"]) $(p).hidden = p !== page;
  const h = $(page).querySelector("h1"); h.tabIndex = -1; h.focus();
}

// ---- the note ----
async function saveNow(announce) {
  const text = $("editor").value;
  if (text === saved) { if (announce) say(current ? "Saved: " + titleOf(text) + "." : "Nothing to save yet."); return; }
  if (!current && !text.trim()) return;
  const first = !saved;
  if (!current) current = await N.newPath();
  await N.write(current, text, first);
  saved = text;
  if (announce) say("Saved: " + titleOf(text) + ".");
  updateAbout();
}
async function openNote(p) {
  await saveNow(false);
  current = p; saved = p ? await N.read(p) : "";
  $("editor").value = saved;
  show("note-page");
  updateAbout();
  $("editor").focus();
}
async function updateAbout() {
  const url = current ? await N.recordingUrl(current) : "";
  $("b-play").disabled = !url;
  $("b-play").textContent = player ? "Stop playing" : (url ? "Play recording" : "No recording yet");
  $("b-record").textContent = recorder ? "Stop recording" : "Record";
  $("about").textContent = current ? titleOf(saved) + "." : "A new note. Type, or choose Dictate.";
}
$("editor").addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(() => saveNow(false), 1500); });

async function step(dir) {
  const all = (await N.library(0)).sort((a, b) => b.modified - a.modified);
  if (!all.length) return say("There are no saved notes yet.");
  let i = all.findIndex(n => n.path === current);
  const j = i < 0 ? 0 : i + dir;
  if (j < 0 || j >= all.length) return say(dir > 0 ? "This is the oldest note." : "This is the newest note.");
  await openNote(all[j].path);
  say(all[j].title + ", " + friendly(all[j].modified) + ".");
}
function dictate() {
  show("note-page");
  const e = $("editor"); e.focus(); e.setSelectionRange(e.value.length, e.value.length);
  say("The cursor is in the note. Press the Windows key and H to start Windows voice typing, and speak. Press Windows+H again to stop.");
}
function readAloud() {
  if (speechSynthesis.speaking) { speechSynthesis.cancel(); return; }
  const t = $("editor").value.trim();
  if (!t) return say("The note is empty.");
  speechSynthesis.speak(new SpeechSynthesisUtterance(t));
}
async function record() {
  if (recorder) { recorder.stop(); return; }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    if (!$("editor").value.trim() && !current) $("editor").value = "Voice recording";
    await saveNow(false);
    if (!current) current = await N.newPath();
    chunks = [];
    recorder = new MediaRecorder(stream);
    recorder.ondataavailable = e => chunks.push(e.data);
    recorder.onstop = async () => {
      stream.getTracks().forEach(t => t.stop());
      const buf = await new Blob(chunks, { type: "audio/webm" }).arrayBuffer();
      await N.saveRecording(current, new Uint8Array(buf));
      recorder = null; updateAbout(); say("Recording saved with the note.");
    };
    recorder.start(); updateAbout();
    say("Recording. Choose Stop recording when you are done.");
  } catch (e) { say("The microphone could not be used: " + e.message); }
}
async function play() {
  if (player) { player.pause(); player = null; updateAbout(); return; }
  const url = current ? await N.recordingUrl(current) : "";
  if (!url) return say("This note has no recording.");
  player = new Audio(url + "?" + Date.now());
  player.onended = () => { player = null; updateAbout(); };
  player.play(); updateAbout();
}
async function removeNote() {
  await saveNow(false);
  if (!current) { $("editor").value = ""; return say("Cleared."); }
  await N.remove(current);
  say("Moved to Deleted notes. You can restore it from the Note Library.");
  current = null; saved = ""; $("editor").value = "";
  const all = (await N.library(0)).sort((a, b) => b.modified - a.modified);
  openNote(all.length ? all[0].path : null);
}

// ---- the library ----
async function library() {
  await saveNow(false);
  show("library-page");
  const shelf = +$("shelf").value, sort = +$("sort").value, q = $("find").value.trim().toLowerCase();
  let list = (await N.library(shelf)).filter(n => !q || n.text.toLowerCase().includes(q));
  list.sort([(a, b) => b.modified - a.modified, (a, b) => a.modified - b.modified,
             (a, b) => a.title.localeCompare(b.title), (a, b) => b.words - a.words][sort]);
  $("count").textContent = `${list.length} ${list.length === 1 ? "note" : "notes"} on ${$("shelf").selectedOptions[0].text}.`;
  const ul = $("notes"); ul.textContent = "";
  for (const n of list) {
    const li = document.createElement("li");
    const h = document.createElement("h2"); h.textContent = n.title; li.append(h);
    const p = document.createElement("p");
    p.textContent = `${friendly(n.modified)}, ${n.words} ${n.words === 1 ? "word" : "words"}${n.recording ? ", with a recording" : ""}. ${n.text.trim().replace(/\s+/g, " ").slice(0, 160)}`;
    li.append(p);
    const add = (label, f) => { const b = document.createElement("button"); b.textContent = `${label}: ${n.title}`; b.onclick = f; li.append(b); };
    if (shelf === 2) {
      add("Restore", async () => { const to = await N.restore(n.path); say("Restored: " + n.title + "."); openNote(to); });
    } else {
      add("Open", () => openNote(n.path));
      add("Delete", async () => { await N.remove(n.path); if (n.path === current) { current = null; saved = ""; $("editor").value = ""; } say("Moved to Deleted notes."); library(); });
    }
    add("Read aloud", () => { speechSynthesis.cancel(); speechSynthesis.speak(new SpeechSynthesisUtterance(n.text)); });
    ul.append(li);
  }
}
for (const id of ["shelf", "sort"]) $(id).onchange = library;
$("find").oninput = library;

// ---- the log ----
async function showLog() {
  await saveNow(false);
  show("log-page");
  const entries = await N.log();
  $("log-count").textContent = entries.length ? `${entries.length} entries, newest first.` : "Nothing saved yet.";
  const ul = $("log"); ul.textContent = "";
  for (const [ms, action, p, title] of entries) {
    const li = document.createElement("li");
    const b = document.createElement("button");
    b.textContent = `${action}: ${title}, ${friendly(+ms)}`;
    b.onclick = async () => { if (await N.exists(p)) openNote(p); else say("That note is no longer there. It may have been deleted or restored."); };
    li.append(b); ul.append(li);
  }
}
$("log-clear").onclick = async () => { if (confirm("Empty the log? Your notes are not deleted.")) { await N.clearLog(); showLog(); } };

// ---- buttons, menu commands ----
const CMDS = {
  new: async () => { await saveNow(false); openNote(null); }, save: () => saveNow(true), library, log: showLog,
  dictate, read: readAloud, record, play, newer: () => step(-1), older: () => step(1),
  copy: () => { N.copy($("editor").value); say("Copied the whole note."); }, delete: removeNote, help: () => show("help-page"),
};
for (const [id, c] of [["b-new", "new"], ["b-dictate", "dictate"], ["b-read", "read"], ["b-record", "record"], ["b-play", "play"],
  ["b-library", "library"], ["b-newer", "newer"], ["b-older", "older"], ["b-copy", "copy"], ["b-delete", "delete"]]) $(id).onclick = CMDS[c];
for (const id of ["lib-back", "log-back", "help-back"]) $(id).onclick = () => { show("note-page"); $("editor").focus(); };
N.onCommand(c => CMDS[c] && CMDS[c]());
window.addEventListener("beforeunload", () => saveNow(false));
(async () => {
  const all = (await N.library(0)).sort((a, b) => b.modified - a.modified);
  openNote(all.length ? all[0].path : null);
})();
