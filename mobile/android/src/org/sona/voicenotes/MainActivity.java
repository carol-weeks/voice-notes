// Voice Notes for Android: jot down or dictate notes. Standard Android controls only, each with a spoken name,
// so TalkBack reads everything. Dictation uses the phone's own speech recognition (on the phone itself when
// it can), reading aloud uses the phone's voice, and a recording can be kept with each note.
// Copyright (C) 2026 Joshua Hildebrand and Carol Weeks. GNU AGPL v3 or later.
package org.sona.voicenotes;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private Notes notes;
    private SharedPreferences prefs;
    private TextToSpeech tts;
    private boolean ttsReady;
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private File current;
    private String savedText = "";
    private EditText editor;
    private TextView status;
    private Button dictateBtn, recordBtn, playBtn;
    private SpeechRecognizer recognizer;
    private boolean dictating, preferOffline = true;
    private MediaRecorder recorder;
    private MediaPlayer player;
    private int libShelf, libSort;
    private String libQuery = "";
    private Runnable pendingAfterPermission;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        notes = new Notes(this);
        prefs = getSharedPreferences("voice-notes", MODE_PRIVATE);
        tts = new TextToSpeech(this, s -> ttsReady = s == TextToSpeech.SUCCESS);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        setContentView(root);
        List<Notes.Note> recent = notes.library(0, 0, "");
        openNote(recent.isEmpty() ? null : recent.get(0).file);
    }

    // ---- small helpers ----
    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private LinearLayout page(String title, boolean scroll) {
        stopDictation();
        root.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(12));
        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
        box.addView(h);
        if (scroll) {
            ScrollView sv = new ScrollView(this);
            sv.addView(box);
            root.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        } else {
            root.addView(box, new LinearLayout.LayoutParams(-1, -1));
        }
        setTitle(title);
        h.postDelayed(() -> h.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null), 150);
        return box;
    }

    private TextView label(LinearLayout box, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setPadding(0, dp(6), 0, dp(4));
        box.addView(t);
        return t;
    }

    private Button button(ViewGroup box, String s, View.OnClickListener on) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setOnClickListener(on);
        box.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private LinearLayout row(LinearLayout box) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(r);
        return r;
    }

    private Button half(LinearLayout row, String s, View.OnClickListener on) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setOnClickListener(on);
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        return b;
    }

    private boolean talkBack() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        return am != null && am.isEnabled() && am.isTouchExplorationEnabled();
    }

    /** Tell the person something: TalkBack says it when it is on, otherwise the phone's voice. */
    private void say(String s) {
        if (status != null) status.setText(s);
        if (talkBack()) root.announceForAccessibility(s);
        else if (ttsReady) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "say");
    }

    private void beep(boolean up) {
        try {
            ToneGenerator t = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
            t.startTone(up ? ToneGenerator.TONE_PROP_ACK : ToneGenerator.TONE_PROP_NACK, 180);
            main.postDelayed(t::release, 400);
        } catch (RuntimeException ignored) { }
    }

    private void withPermission(String perm, Runnable r) {
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) { r.run(); return; }
        pendingAfterPermission = r;
        requestPermissions(new String[] {perm}, 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pendingAfterPermission != null) pendingAfterPermission.run();
        else if (pendingAfterPermission != null) say("Voice Notes needs the microphone for that. You can allow it in the phone's settings.");
        pendingAfterPermission = null;
    }

    // ---- the note ----
    private void openNote(File f) {
        saveNow(false);
        current = f;
        savedText = f == null ? "" : Notes.read(f);
        showEditor();
    }

    private void showEditor() {
        LinearLayout box = page("Voice Notes", false);
        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        box.addView(status);
        LinearLayout r1 = row(box);
        half(r1, "New note", v -> finishNote(() -> openNote(null)));
        dictateBtn = half(r1, "Dictate", v -> toggleDictation());
        LinearLayout r2 = row(box);
        half(r2, "Read aloud", v -> readAloud());
        recordBtn = half(r2, "Record", v -> toggleRecording());
        LinearLayout r3 = row(box);
        playBtn = half(r3, "Play recording", v -> playRecording());
        half(r3, "Note Library", v -> finishNote(this::showLibrary));
        LinearLayout r4 = row(box);
        half(r4, "Newer note", v -> stepNote(-1));
        half(r4, "Older note", v -> stepNote(1));
        LinearLayout r5 = row(box);
        half(r5, "Share", v -> share());
        half(r5, "More", v -> moreMenu());
        TextView lab = label(box, "Note text");
        editor = new EditText(this);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        editor.setText(savedText);
        editor.setSelection(editor.getText().length());
        editor.setId(View.generateViewId());
        lab.setLabelFor(editor.getId());
        box.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1f));
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                main.removeCallbacks(autosave);
                main.postDelayed(autosave, 1500);
            }
        });
        updateButtons();
        status.setText(current == null ? "A new note. Type, or choose Dictate and speak."
                : Notes.titleOf(savedText) + ", saved " + Notes.friendlyTime(current.lastModified()) + ".");
    }

    private final Runnable autosave = () -> saveNow(false);

    /** Saves the note when it changed. Returns true when something was saved. */
    private boolean saveNow(boolean announce) {
        if (editor == null) return false;
        String text = editor.getText().toString();
        if (text.equals(savedText)) { if (announce) say(current == null ? "Nothing to save yet." : "Saved: " + Notes.titleOf(text) + "."); return false; }
        if (current == null && text.trim().isEmpty()) return false;
        try {
            if (current == null) current = notes.newNoteFile();
            Notes.write(current, text);
            boolean first = savedText.isEmpty();
            savedText = text;
            notes.logEvent(first ? "Saved new" : "Saved", current, text);
            if (announce) say("Saved: " + Notes.titleOf(text) + ".");
            return true;
        } catch (IOException e) {
            say("The note could not be saved: " + e.getMessage());
            return false;
        }
    }

    /** Leaving a changed note: save it (the desktop app asks Save, Delete or Keep writing; see Settings). */
    private void finishNote(Runnable then) {
        stopDictation();
        stopRecording();
        if (editor == null || !prefs.getBoolean("askOnClose", false) || editor.getText().toString().equals(savedText)
                || editor.getText().toString().trim().isEmpty()) {
            saveNow(false);
            then.run();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Save this note?").setMessage(Notes.titleOf(editor.getText().toString()))
                .setPositiveButton("Save", (d, w) -> { saveNow(true); then.run(); })
                .setNeutralButton("Keep writing", null)
                .setNegativeButton("Delete", (d, w) -> {
                    saveNow(false);
                    if (current != null) { notes.delete(current); say("Moved to Deleted notes."); }
                    current = null; savedText = ""; editor = null;
                    then.run();
                }).show();
    }

    private void stepNote(int dir) {
        List<Notes.Note> all = notes.library(0, 0, "");
        if (all.isEmpty()) { say("There are no saved notes yet."); return; }
        int i = -1;
        for (int k = 0; k < all.size(); k++) if (all.get(k).file.equals(current)) i = k;
        int j = i < 0 ? 0 : i + dir;
        if (j < 0 || j >= all.size()) { say(dir > 0 ? "This is the oldest note." : "This is the newest note."); return; }
        Notes.Note n = all.get(j);
        finishNote(() -> { openNote(n.file); say(n.title + ", " + Notes.friendlyTime(n.modified) + "."); });
    }

    private void updateButtons() {
        if (dictateBtn != null) dictateBtn.setText(dictating ? "Stop dictating" : "Dictate");
        if (recordBtn != null) recordBtn.setText(recorder != null ? "Stop recording" : "Record");
        boolean hasRec = current != null && Notes.recordingOf(current).exists();
        if (playBtn != null) {
            playBtn.setEnabled(hasRec);
            playBtn.setText(player != null ? "Stop playing" : (hasRec ? "Play recording" : "No recording yet"));
        }
    }

    // ---- dictation ----
    private void toggleDictation() {
        if (dictating) { stopDictation(); say("Stopped dictating."); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("This phone has no speech recognition. Install Google's speech services, or type the note.");
            return;
        }
        withPermission(Manifest.permission.RECORD_AUDIO, this::startDictation);
    }

    private void startDictation() {
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) { beep(true); }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onPartialResults(Bundle p) { }
                @Override public void onEvent(int t, Bundle p) { }
                @Override public void onError(int error) {
                    if (!dictating) return;
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { listen(); return; }
                    // 12 and 13: the language is not on the phone for offline use: use the phone's normal recognition.
                    if ((error == 12 || error == 13) && preferOffline) { preferOffline = false; listen(); return; }
                    dictating = false;
                    beep(false);
                    updateButtons();
                    String why;
                    if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == 12 || error == 13)
                        why = "Dictation needs the internet on this phone, or the offline speech pack for your language "
                            + "(in the phone's settings, under speech recognition). Dictation stopped.";
                    else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                        why = "Voice Notes needs the microphone for dictation. You can allow it in the phone's settings.";
                    else if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
                        why = "The phone's speech recognition is busy. Try Dictate again in a moment.";
                    else why = "Dictation stopped (speech recognition error " + error + ").";
                    say(why);
                }
                @Override public void onResults(Bundle r) {
                    ArrayList<String> got = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (got != null && !got.isEmpty() && editor != null) insertDictated(got.get(0));
                    if (dictating) listen();
                }
            });
        }
        dictating = true;
        updateButtons();
        listen();
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline);
        recognizer.startListening(i);
    }

    /** Puts the words where the cursor is, with a space or capital letter as needed, and reads them back. */
    private void insertDictated(String words) {
        Editable e = editor.getText();
        int at = Math.max(0, editor.getSelectionStart());
        String before = e.subSequence(0, at).toString();
        String w = words.trim();
        if (w.isEmpty()) return;
        boolean sentence = before.trim().isEmpty() || before.trim().matches(".*[.!?]$");
        if (sentence) w = w.substring(0, 1).toUpperCase(Locale.getDefault()) + w.substring(1);
        if (!before.isEmpty() && !before.endsWith(" ") && !before.endsWith("\n")) w = " " + w;
        e.insert(at, w);
        editor.setSelection(at + w.length());
        say(words.trim());
    }

    private void stopDictation() {
        if (recognizer != null && dictating) { recognizer.stopListening(); recognizer.cancel(); }
        dictating = false;
        updateButtons();
    }

    // ---- reading aloud ----
    private void readAloud() {
        if (!ttsReady) { say("The phone's voice is not ready yet."); return; }
        if (tts.isSpeaking()) { tts.stop(); return; }
        String text = editor.getText().toString().trim();
        if (text.isEmpty()) { say("The note is empty."); return; }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "note");
    }

    // ---- recordings ----
    private void toggleRecording() {
        if (recorder != null) { stopRecording(); say("Recording saved with the note."); return; }
        withPermission(Manifest.permission.RECORD_AUDIO, this::startRecording);
    }

    private void startRecording() {
        stopPlaying();
        if (editor.getText().toString().trim().isEmpty() && current == null) editor.setText(getString(R.string.recording_note));
        saveNow(false);
        if (current == null) current = notes.newNoteFile();
        try {
            MediaRecorder r = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(128000);
            r.setAudioSamplingRate(44100);
            r.setOutputFile(Notes.recordingOf(current).getPath());
            r.prepare();
            beep(true);
            r.start();
            recorder = r;
            updateButtons();
            say("Recording. Choose Stop recording when you are done.");
        } catch (IOException | RuntimeException e) {
            say("The recording could not start: " + e.getMessage());
        }
    }

    private void stopRecording() {
        if (recorder == null) return;
        try { recorder.stop(); } catch (RuntimeException ignored) { }
        recorder.release();
        recorder = null;
        beep(false);
        updateButtons();
    }

    private void playRecording() {
        if (player != null) { stopPlaying(); return; }
        if (current == null || !Notes.recordingOf(current).exists()) { say("This note has no recording."); return; }
        try {
            player = new MediaPlayer();
            player.setDataSource(Notes.recordingOf(current).getPath());
            player.setOnCompletionListener(p -> stopPlaying());
            player.prepare();
            player.start();
            updateButtons();
        } catch (IOException e) {
            player = null;
            say("The recording could not be played.");
        }
    }

    private void stopPlaying() {
        if (player != null) { player.release(); player = null; }
        updateButtons();
    }

    // ---- share, copy, delete, settings ----
    private void share() {
        String text = editor.getText().toString();
        if (text.trim().isEmpty()) { say("The note is empty."); return; }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .putExtra(Intent.EXTRA_SUBJECT, Notes.titleOf(text));
        startActivity(Intent.createChooser(i, "Share the note"));
    }

    private void moreMenu() {
        String[] items = {"Save now", "Copy the whole note", "Delete this note", "Saved Notes Log", "Settings", "Help"};
        new AlertDialog.Builder(this).setTitle("More").setItems(items, (d, w) -> {
            switch (w) {
                case 0: saveNow(true); break;
                case 1:
                    ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                            .setPrimaryClip(android.content.ClipData.newPlainText("note", editor.getText().toString()));
                    say("Copied the whole note.");
                    break;
                case 2:
                    saveNow(false);
                    if (current == null) { editor.setText(""); say("Cleared."); break; }
                    notes.delete(current);
                    say("Moved to Deleted notes. You can restore it from the Note Library.");
                    current = null; savedText = ""; editor = null;
                    List<Notes.Note> left = notes.library(0, 0, "");
                    openNote(left.isEmpty() ? null : left.get(0).file);
                    break;
                case 3: finishNote(this::showLog); break;
                case 4: finishNote(this::showSettings); break;
                default: finishNote(this::showHelp);
            }
        }).show();
    }

    // ---- the Note Library ----
    private void showLibrary() {
        LinearLayout box = page("Note Library", false);
        TextView shelfLab = label(box, "Shelf");
        Spinner shelf = spinner(Notes.SHELVES, libShelf);
        shelfLab.setLabelFor(shelf.getId());
        box.addView(shelf);
        TextView sortLab = label(box, "Sort");
        Spinner sort = spinner(Notes.SORTS, libSort);
        sortLab.setLabelFor(sort.getId());
        box.addView(sort);
        TextView findLab = label(box, "Find words");
        EditText find = new EditText(this);
        find.setSingleLine(true);
        find.setText(libQuery);
        find.setId(View.generateViewId());
        findLab.setLabelFor(find.getId());
        box.addView(find);
        TextView count = label(box, "");
        ListView list = new ListView(this);
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        button(box, "Back to the note", v -> showEditor());
        List<Notes.Note> shown = new ArrayList<>();
        ArrayAdapter<Notes.Note> ad = new ArrayAdapter<Notes.Note>(this, android.R.layout.simple_list_item_1, shown) {
            @Override public View getView(int pos, View v, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, v, parent);
                Notes.Note n = getItem(pos);
                String preview = n.text.trim().replaceAll("\\s+", " ");
                if (preview.length() > 120) preview = preview.substring(0, 120) + "...";
                t.setText(n.title + "\n" + Notes.friendlyTime(n.modified) + ", " + n.words + (n.words == 1 ? " word" : " words")
                        + (n.recording ? ", with a recording" : "") + "\n" + preview);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                return t;
            }
        };
        list.setAdapter(ad);
        Runnable refresh = () -> {
            libShelf = shelf.getSelectedItemPosition();
            libSort = sort.getSelectedItemPosition();
            libQuery = find.getText().toString();
            shown.clear();
            shown.addAll(notes.library(libShelf, libSort, libQuery));
            ad.notifyDataSetChanged();
            count.setText(shown.size() + (shown.size() == 1 ? " note" : " notes") + " on " + Notes.SHELVES[libShelf] + ".");
        };
        AdapterView.OnItemSelectedListener l = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { refresh.run(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        };
        shelf.setOnItemSelectedListener(l);
        sort.setOnItemSelectedListener(l);
        find.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        });
        list.setOnItemClickListener((p, v, pos, id) -> noteMenu(shown.get(pos), refresh));
        refresh.run();
    }

    private Spinner spinner(String[] items, int sel) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(sel);
        s.setId(View.generateViewId());
        return s;
    }

    private void noteMenu(Notes.Note n, Runnable refresh) {
        boolean deleted = libShelf == 2;
        String[] items = deleted ? new String[] {"Restore", "Read aloud"} : new String[] {"Open", "Read aloud", "Delete"};
        new AlertDialog.Builder(this).setTitle(n.title).setItems(items, (d, w) -> {
            String what = items[w];
            if (what.equals("Open")) openNote(n.file);
            else if (what.equals("Read aloud")) { if (ttsReady) tts.speak(n.text, TextToSpeech.QUEUE_FLUSH, null, "lib"); }
            else if (what.equals("Delete")) { notes.delete(n.file); say("Moved to Deleted notes."); refresh.run(); }
            else { File to = notes.restore(n.file); say("Restored: " + n.title + "."); openNote(to); }
        }).show();
    }

    // ---- the Saved Notes Log ----
    private void showLog() {
        LinearLayout box = page("Saved Notes Log", false);
        List<String[]> entries = notes.readLog();
        label(box, entries.isEmpty() ? "Nothing saved yet." : entries.size() + " entries, newest first. Choose one to open its note.");
        ListView list = new ListView(this);
        List<String> rows = new ArrayList<>();
        for (String[] e : entries) rows.add(e[1] + ": " + e[3] + ", " + Notes.friendlyTime(Long.parseLong(e[0])));
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        list.setOnItemClickListener((p, v, pos, id) -> {
            File f = new File(entries.get(pos)[2]);
            if (f.exists()) openNote(f); else say("That note is no longer there. It may have been deleted or restored.");
        });
        button(box, "Clear log", v -> new AlertDialog.Builder(this).setMessage("Empty the log? Your notes are not deleted.")
                .setPositiveButton("Clear log", (d, w) -> { notes.clearLog(); showLog(); }).setNegativeButton("Cancel", null).show());
        button(box, "Back to the note", v -> showEditor());
    }

    // ---- settings and help ----
    private void showSettings() {
        LinearLayout box = page("Settings", true);
        CheckBox ask = new CheckBox(this);
        ask.setText("When I leave a changed note, ask: Save, Delete or Keep writing");
        ask.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        ask.setChecked(prefs.getBoolean("askOnClose", false));
        ask.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean("askOnClose", on).apply());
        box.addView(ask);
        label(box, "Notes are plain text files in " + notes.folder().getPath()
                + ". On a computer connected by USB, they are in Android, data, " + getPackageName() + ", files, Documents, Voice Notes.");
        button(box, "Back to the note", v -> showEditor());
    }

    private void showHelp() {
        LinearLayout box = page("Help", true);
        label(box, "Type a note, or choose Dictate and speak. You hear a beep when the phone listens; the words go where your "
                + "cursor is and are read back to you. Choose Stop dictating to stop. Notes save by themselves.");
        label(box, "Read aloud reads the whole note with the phone's voice; choose it again to stop. Record keeps a recording "
                + "with the note, and Play recording plays it.");
        label(box, "The Note Library has three shelves: all notes, notes with recordings, and deleted notes. Sort them, find "
                + "words, and choose a note to open, read, delete or restore it. Newer note and Older note step through your notes.");
        label(box, "Dictation uses the phone's own speech recognition. Many phones can do it without the internet once the "
                + "offline speech pack for your language is downloaded in the phone's settings.");
        button(box, "Back to the note", v -> showEditor());
    }

    @Override public void onBackPressed() {
        if (editor == null || !getTitle().toString().equals("Voice Notes")) { showEditor(); return; }
        finishNote(super::onBackPressed);
    }

    @Override protected void onPause() {
        saveNow(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopRecording();
        stopPlaying();
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}
