// Voice Notes for Windows: what the window may ask of the app (only notes inside Documents\Voice Notes).
const { contextBridge, ipcRenderer } = require("electron");
const inv = (c, ...a) => ipcRenderer.invoke(c, ...a);
contextBridge.exposeInMainWorld("NotesApp", {
  library: shelf => inv("library", shelf), read: p => inv("read", p), newPath: () => inv("new-path"),
  write: (p, t, first) => inv("write", p, t, first), remove: p => inv("delete", p), restore: p => inv("restore", p),
  saveRecording: (p, bytes) => inv("save-recording", p, bytes), recordingUrl: p => inv("recording-url", p),
  log: () => inv("log"), clearLog: () => inv("clear-log"), exists: p => inv("exists", p),
  folder: () => ipcRenderer.sendSync("folder"), openFolder: () => ipcRenderer.send("open-folder"),
  copy: t => ipcRenderer.send("copy", t), isScreenReaderOn: () => ipcRenderer.sendSync("reader"),
  onCommand: f => ipcRenderer.on("cmd", (_e, c) => f(c)),
});
