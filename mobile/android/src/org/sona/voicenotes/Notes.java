// Voice Notes for Android: the notes themselves, as in the desktop app. Each note is a plain text file in
// Documents/Voice Notes (inside the app's own storage), a recording sits next to it with the same name,
// deleted notes go to the Deleted folder, and the Saved Notes Log lists every save, delete and restore.
// Copyright (C) 2026 Joshua Hildebrand and Carol Weeks. GNU AGPL v3 or later.
package org.sona.voicenotes;

import android.content.Context;
import android.os.Environment;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

final class Notes {
    static final String[] SHELVES = {"All notes", "Notes with recordings", "Deleted notes"};
    static final String[] SORTS = {"Newest first", "Oldest first", "By name", "Longest first"};

    static final class Note {
        File file;
        String title;
        long modified;
        int words;
        boolean recording;
        String text;
    }

    private final File dir, deleted, log;

    Notes(Context c) {
        File base = c.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (base == null) base = new File(c.getFilesDir(), "Documents");
        dir = new File(base, "Voice Notes");
        deleted = new File(dir, "Deleted");
        log = new File(c.getFilesDir(), "saved-log.txt");
        deleted.mkdirs();
    }

    File folder() { return dir; }

    static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (IOException e) { return ""; }
    }

    static void write(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
        if (!tmp.renameTo(f)) throw new IOException("could not save " + f.getName());
    }

    /** The first line, or "Empty note". */
    static String titleOf(String text) {
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty()) return t.length() > 60 ? t.substring(0, 60).trim() + "..." : t;
        }
        return "Empty note";
    }

    static File recordingOf(File note) { return new File(note.getPath().replaceAll("\\.txt$", ".m4a")); }

    static String friendlyTime(long ms) {
        long now = System.currentTimeMillis(), d = (now - ms) / 1000;
        if (d < 60) return "just now";
        if (d < 3600) return (d / 60) + (d / 60 == 1 ? " minute ago" : " minutes ago");
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.US);
        if (day.format(new Date(ms)).equals(day.format(new Date(now))))
            return "today at " + new SimpleDateFormat("h:mm a", Locale.US).format(new Date(ms));
        if (day.format(new Date(ms)).equals(day.format(new Date(now - 86400000L))))
            return "yesterday at " + new SimpleDateFormat("h:mm a", Locale.US).format(new Date(ms));
        return new SimpleDateFormat("MMMM d, yyyy 'at' h:mm a", Locale.US).format(new Date(ms));
    }

    private Note load(File f) {
        Note n = new Note();
        n.file = f;
        n.text = read(f);
        n.title = titleOf(n.text);
        n.modified = f.lastModified();
        String t = n.text.trim();
        n.words = t.isEmpty() ? 0 : t.split("\\s+").length;
        n.recording = recordingOf(f).exists();
        return n;
    }

    List<Note> library(int shelf, int sort, String query) {
        File[] files = (shelf == 2 ? deleted : dir).listFiles((d, name) -> name.endsWith(".txt"));
        List<Note> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (files != null) for (File f : files) {
            Note n = load(f);
            if (shelf == 1 && !n.recording) continue;
            if (!q.isEmpty() && !n.text.toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(n);
        }
        switch (sort) {
            case 1: Collections.sort(out, (a, b) -> Long.compare(a.modified, b.modified)); break;
            case 2: Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title)); break;
            case 3: Collections.sort(out, (a, b) -> Integer.compare(b.words, a.words)); break;
            default: Collections.sort(out, (a, b) -> Long.compare(b.modified, a.modified));
        }
        return out;
    }

    File newNoteFile() {
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date());
        File f = new File(dir, "Note " + stamp + ".txt");
        for (int i = 2; f.exists(); i++) f = new File(dir, "Note " + stamp + " " + i + ".txt");
        return f;
    }

    /** Moves a note (and its recording) to the Deleted folder. Returns the new place. */
    File delete(File note) {
        File to = new File(deleted, note.getName());
        for (int i = 2; to.exists(); i++) to = new File(deleted, note.getName().replace(".txt", " " + i + ".txt"));
        String text = read(note);
        note.renameTo(to);
        File rec = recordingOf(note);
        if (rec.exists()) rec.renameTo(recordingOf(to));
        logEvent("Deleted", to, text);
        return to;
    }

    File restore(File deletedNote) {
        File to = new File(dir, deletedNote.getName());
        for (int i = 2; to.exists(); i++) to = new File(dir, deletedNote.getName().replace(".txt", " " + i + ".txt"));
        deletedNote.renameTo(to);
        File rec = recordingOf(deletedNote);
        if (rec.exists()) rec.renameTo(recordingOf(to));
        logEvent("Restored", to, read(to));
        return to;
    }

    // ---- the Saved Notes Log: "time|action|path|title", newest last in the file ----
    void logEvent(String action, File note, String text) {
        String line = System.currentTimeMillis() + "|" + action + "|" + note.getPath() + "|" + titleOf(text).replace("|", " ") + "\n";
        try (FileOutputStream out = new FileOutputStream(log, true)) { out.write(line.getBytes(StandardCharsets.UTF_8)); }
        catch (IOException ignored) { }
    }

    /** Newest first: {time, action, path, title}. */
    List<String[]> readLog() {
        List<String[]> out = new ArrayList<>();
        for (String line : read(log).split("\n")) {
            String[] p = line.split("\\|", 4);
            if (p.length == 4) out.add(0, p);
        }
        return out;
    }

    void clearLog() { log.delete(); }
}
