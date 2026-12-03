package io.github.juntang1004.ttkeyboard;

// Clipboard and sketch part of the user-authored DOROK 4.3.1 Ext.java (a08f1aa), moved from Ext's
// static fields into one instance per KeyboardService. Ported methods: watchClipboard, readPrimaryClip,
// clipHistoryChanged, acceptsImage, refreshClipChip, pasteClipItem, pasteLatestClip, onToolClip (panel
// part), SketchEditor, onToolSketch, dismissSketch, closeSketch, invalidateSketchEditor, saveSketch,
// finishSketch, btn/shape/bg/tick/noFocus, toolFill. Adapters: the Ext toolbar views (tbChip, panels
// in stackRef) belong to the host, which receives Chip/View objects. mTypeText -> textSink. Ext's
// window-visibility hook -> setActive. The 0.4 private-editor rules are kept: no collection, chip
// or paste in password/no-learning editors, and no backfill of a clip copied during one.

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/** Clipboard events remain observable by the selected IME after its keyboard is hidden. */
final class ImageClipboardController {
    /** Toolbar "최근 복사" chip: a 5-character text preview or "붙여넣기" with a thumbnail. */
    static final class Chip {
        final String label;
        final Bitmap thumbnail;
        final boolean image;
        Chip(String label, Bitmap thumbnail, boolean image) {
            this.label = label;
            this.thumbnail = thumbnail;
            this.image = image;
        }
    }

    static final Executor sketchExports = Executors.newSingleThreadExecutor();
    private final InputMethodService svc;
    private final Handler H = new Handler(Looper.getMainLooper());
    private final ClipboardManager clipMgr;
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener;
    private final Runnable historyChanged = this::clipHistoryChanged;
    private static final String PRIVATE_TIME = "last_private_clip_time";
    private static final String SAMSUNG_NOTES = "com.samsung.android.app.notes";
    private Runnable listener;
    private Predicate<String> textSink;
    private boolean visible, destroyed, primaryFromPrivate;
    private volatile boolean allowedEditor = true;
    private volatile boolean imageOnlyEditor;
    private String lastOrdinaryPackage;
    private boolean selectionToolbar;
    private Chip lastOrdinaryChip;
    private Chip selectionTextChip;
    private long selectionEntryClipTime;
    private long imageSelectionEntryTime, imageSelectionClipTime;
    private volatile long editorGeneration;
    private long privateEntryTime, lastPrivateTime;
    private boolean privateClipIdentifiedOnExit;
    // DOROK a276b5e: a published capture may arrive without a matching MediaStore notification.
    private final Runnable pollScreenshots = new Runnable() {
        @Override public void run() {
            if (visible && allowedEditor && !destroyed && AutoScreenshots.checkRecent(svc)) {
                H.postDelayed(this, 3000);
            }
        }
    };

    // Ext clipboard state
    private WeakReference<ClipPanel> clipPanel = new WeakReference<>(null);
    private String latestClip;
    private boolean sensitiveClip;
    private long primaryTime;
    private MixedClips.Item chipImage;
    private Bitmap chipBitmap;
    private Chip chip;

    // Ext sketch state
    private SketchPanel sketchPanel;
    private SketchEditor sketchEditor;
    private Runnable sketchClose;
    private long sketchSession;
    private boolean sketchSaving;

    ImageClipboardController(InputMethodService service) {
        svc = service;
        clipMgr = service.getSystemService(ClipboardManager.class);
        allowedEditor = !ImageClipboardSettings.editorBlocked(svc);
        lastPrivateTime = ImageClipboardSettings.prefs(svc).getLong(PRIVATE_TIME, 0);
        clipListener = () -> {
            // A copy made while a private editor had focus is never backfilled later.
            boolean privateCopy = !allowedEditor;
            if (privateCopy) rememberPrivateTime(descriptionTime());
            // Capture the published items before a second copy can replace them. Keep
            // the editor-generation check for the worker and update the toolbar on main.
            long generation = editorGeneration;
            boolean allowText = !imageOnlyEditor;
            ClipData published = privateCopy ? null : primaryItems();
            H.post(() -> {
                if (destroyed) return;
                if (published != null && published.getDescription().getTimestamp() != lastPrivateTime)
                    MixedClips.observe(svc, published, () -> allowedEditor && editorGeneration == generation, allowText);
                primaryFromPrivate = privateCopy;
                readPrimaryClip();
            });
        };
        MixedClips.listen(historyChanged);
        watchClipboard();
    }

    void setOnChangedListener(Runnable changed) { listener = changed; }

    /** Ext used mTypeText; the host flushes its composer and commits the text. */
    void setTextSink(Predicate<String> commit) { textSink = commit; }

    // ---------------------------------------------------------------- lifecycle adapters

    void setEditor(EditorInfo info) {
        boolean sameApp = info != null && info.packageName != null && info.packageName.equals(lastOrdinaryPackage);
        boolean nextSelection = sameApp && hasNoTextSelection(info);
        if (!nextSelection || !selectionToolbar) {
            selectionTextChip = null;
            selectionEntryClipTime = primaryTime > 0 ? primaryTime : descriptionTime();
        }
        selectionToolbar = nextSelection;
        if (info != null) {
            boolean ordinary = editorSupportsTools(info);
            boolean idle = isNonEditingWindow(info);
            if (!sameApp || (!ordinary && !selectionToolbar)) lastOrdinaryChip = null;
            // Image selection in a rich editor may keep a real connection but lose its text
            // selection. Follow DOROK's image import for this same-editor transition.
            setImageSelection(!ordinary && !idle && isImageSelectionWindow(info));
            if (ordinary) lastOrdinaryPackage = info.packageName;
            else if (!selectionToolbar && !imageOnlyEditor && (!idle || (info.packageName != null
                    && !info.packageName.equals(lastOrdinaryPackage)))) lastOrdinaryPackage = null;
            updateEligibility(ordinary || idle || imageOnlyEditor);
        }
        ImageClipboardSettings.setEditorBlocked(svc, !allowedEditor);
        invalidateSketch();
        if (allowedEditor && (selectionToolbar || info != null && SAMSUNG_NOTES.equals(info.packageName))) readPrimaryClip();
        else refreshClipChip();
    }

    /** Ext.wrap onWindowVisibilityChanged. */
    void setActive(boolean active) {
        H.removeCallbacks(pollScreenshots);
        visible = active;
        if (destroyed) return;
        if (active) {
            AutoScreenshots.refresh(svc);
            H.postDelayed(pollScreenshots, 3000);
            readPrimaryClip();
        } else {
            invalidateSketch();
            if (selectionToolbar) readPrimaryClip();
            else refreshClipChip();
        }
    }

    void finishEditor() {
        H.removeCallbacks(pollScreenshots);
        visible = false;
        selectionToolbar = false;
        selectionTextChip = null;
        updateEligibility(true);
        setImageSelection(false);
        ImageClipboardSettings.setEditorBlocked(svc, false);
        invalidateSketch();
        refreshClipChip();
    }

    void destroy() {
        H.removeCallbacks(pollScreenshots);
        invalidateSketch();
        updateEligibility(true);
        destroyed = true;
        if (clipMgr != null) clipMgr.removePrimaryClipChangedListener(clipListener);
        ImageClipboardSettings.setEditorBlocked(svc, false);
        MixedClips.unlisten(historyChanged);
        listener = null;
        clipPanel.clear();
    }

    private boolean usable() {
        EditorInfo info = svc.getCurrentInputEditorInfo();
        return visible && !destroyed && allowedEditor && editorSupportsTools(info);
    }

    boolean selectionToolbar() { return selectionToolbar; }

    Chip toolbarChip() {
        if (!selectionToolbar) return chip();
        return selectionTextChip != null ? selectionTextChip : lastOrdinaryChip;
    }

    private long descriptionTime() {
        if (clipMgr == null) return 0;
        try {
            android.content.ClipDescription description = clipMgr.getPrimaryClipDescription();
            return description == null ? 0 : description.getTimestamp();
        } catch (SecurityException denied) { return 0; }
    }

    private void updateEligibility(boolean next) {
        if (next == allowedEditor) return;
        long time = descriptionTime();
        if (next) {
            // Android can withhold primary-clip callbacks while the IME window is hidden.
            if (time != privateEntryTime) rememberPrivateTime(time);
            privateClipIdentifiedOnExit = time > 0 && time == lastPrivateTime;
        } else {
            privateEntryTime = time;
            privateClipIdentifiedOnExit = false;
            editorGeneration++;
        }
        allowedEditor = next;
    }

    private void rememberPrivateTime(long time) {
        if (time <= 0 || time == lastPrivateTime) return;
        lastPrivateTime = time;
        ImageClipboardSettings.prefs(svc).edit().putLong(PRIVATE_TIME, time).apply();
    }

    private boolean editorSupportsTools(EditorInfo info) {
        return info != null && (EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions)
                || EditorPolicy.allowsSearchClipboard(info)
                || Calib.trainingFor(svc, info));
    }

    private void setImageSelection(boolean selected) {
        if (selected == imageOnlyEditor) return;
        long time = descriptionTime();
        if (selected) imageSelectionEntryTime = time;
        else if (time != imageSelectionEntryTime) imageSelectionClipTime = time;
        imageOnlyEditor = selected;
    }

    private static boolean hasNoTextSelection(EditorInfo info) {
        return info.inputType == android.text.InputType.TYPE_NULL
                && (info.imeOptions & (EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        | EditorInfo.IME_FLAG_FORCE_ASCII)) == 0
                && info.initialSelStart < 0 && info.initialSelEnd < 0;
    }

    private boolean isImageSelectionWindow(EditorInfo info) {
        // Notes can switch to a rich/object editor with a real connection and a view ID.
        // Clipboard image capture in that app is independent of its typing-assistance flags.
        if (SAMSUNG_NOTES.equals(info.packageName)) {
            return (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
                    && !EditorPolicy.passwordText(info.inputType) && !EditorPolicy.numericPassword(info.inputType);
        }
        return hasNoTextSelection(info) && info.fieldId <= 0 && info.packageName != null
                && info.packageName.equals(lastOrdinaryPackage);
    }

    private boolean isNonEditingWindow(EditorInfo info) {
        if (!hasNoTextSelection(info)) return false;
        // Android can start input for a focused window without an editor. In that case
        // getCurrentInputConnection() returns the binding's fallback, not a field connection.
        InputConnection current = svc.getCurrentInputConnection();
        android.view.inputmethod.InputBinding binding = svc.getCurrentInputBinding();
        return current == null || (binding != null && current == binding.getConnection());
    }

    private void changed() {
        if (!destroyed && listener != null) listener.run();
    }

    // ---------------------------------------------------------------- Ext clipboard

    private void watchClipboard() {
        AutoScreenshots.refresh(svc);
        if (clipMgr == null) return;
        clipMgr.addPrimaryClipChangedListener(clipListener);
        readPrimaryClip();
    }

    private ClipData primaryItems() {
        try { return clipMgr.getPrimaryClip(); }
        catch (SecurityException denied) { return null; }
    }

    private void readPrimaryClip() {
        if (destroyed || clipMgr == null) return;
        latestClip = null;
        selectionTextChip = null;
        sensitiveClip = false;
        primaryTime = 0;
        try {
            long time = descriptionTime();
            // A later public copy can replace the known private one without a listener callback.
            if (time > 0 && (time == lastPrivateTime || (allowedEditor && privateClipIdentifiedOnExit))) {
                primaryFromPrivate = time == lastPrivateTime;
            }
            android.content.ClipData data = allowedEditor && !primaryFromPrivate ? primaryItems() : null;
            if (data != null && data.getItemCount() > 0) {
                android.content.ClipDescription d = data.getDescription();
                primaryTime = d.getTimestamp();
                // The clipboard can change between reading its description and fetching the items.
                if (primaryTime > 0 && primaryTime == lastPrivateTime) {
                    primaryFromPrivate = true;
                    refreshClipChip();
                    return;
                }
                sensitiveClip = d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false);
                android.content.ClipData.Item first = data.getItemAt(0);
                boolean allowText = !imageOnlyEditor && (primaryTime == 0 || primaryTime != imageSelectionClipTime);
                if (first.getUri() == null && first.getText() != null
                        && ClipItemImages.sources(svc, first, d.hasMimeType("text/html")).isEmpty()) {
                    String text = first.getText().toString();
                    if (allowText) latestClip = text;
                    if (selectionToolbar && primaryTime != selectionEntryClipTime && !text.isEmpty())
                        selectionTextChip = textChip(text, sensitiveClip);
                }
                long generation = editorGeneration;
                MixedClips.observe(svc, data, () -> allowedEditor && editorGeneration == generation, allowText);
            }
        } catch (SecurityException ignored) {}
        refreshClipChip();
    }

    private void clipHistoryChanged() {
        if (destroyed) return;
        ClipPanel panel = clipPanel.get();
        if (panel != null && panel.isAttachedToWindow()) panel.refresh();
        refreshClipChip();
    }

    private boolean acceptsImage(MixedClips.Item item) {
        return ClipImages.accepts(svc.getCurrentInputEditorInfo(), ClipImages.mime(item.uri()));
    }

    private void refreshClipChip() {
        if (destroyed) return;
        MixedClips.Item image = null;
        List<MixedClips.Item> entries = MixedClips.items(svc);
        if (!entries.isEmpty()) {
            MixedClips.Item first = entries.get(0);
            if (first.image && (primaryTime > 0 || first.screenshot) && (!sensitiveClip || first.screenshot)
                    && first.time >= primaryTime && acceptsImage(first)) image = first;
        }
        // The host applies the original tb_clipchip/tb_clip/correction-strip conditions.
        boolean show = usable() && !primaryFromPrivate && (image != null || (latestClip != null && !latestClip.isEmpty()));
        if (image != chipImage || image == null) chipBitmap = null;
        MixedClips.Item previous = chipImage;
        chipImage = show ? image : null;
        if (show && image != null) {
            chip = new Chip("붙여넣기", chipBitmap, true);
            if (previous != image || chipBitmap == null) {
                final MixedClips.Item request = image;
                MixedClips.preview(svc, image, dp(20), dp(20), bitmap -> {
                    if (bitmap == null || request != chipImage) return;
                    chipBitmap = bitmap;
                    chip = new Chip("붙여넣기", bitmap, true);
                    if (usable()) lastOrdinaryChip = chip;
                    changed();
                });
            }
        } else if (show) {
            chip = textChip(latestClip, sensitiveClip);
        } else {
            chip = null;
        }
        if (usable()) lastOrdinaryChip = sensitiveClip && image == null ? null : chip;
        changed();
    }

    private static Chip textChip(String text, boolean sensitive) {
        if (sensitive) return new Chip("민감 정보", null, false);
        String one = text.replace('\n', ' ').replace('\r', ' ').trim();
        int end = one.offsetByCodePoints(0, Math.min(5, one.codePointCount(0, one.length())));
        return new Chip(one.isEmpty() ? "␣" : one.substring(0, end), null, false);
    }

    /** Current toolbar chip, or null when Ext would hide tbChip. */
    Chip chip() { return usable() ? chip : null; }

    /** Ext.pasteClipItem without closeTools (the caller closes its panel on true). */
    boolean paste(MixedClips.Item item) {
        if (!usable()) return false;
        if (item.image && !acceptsImage(item)) return false;
        if (item.image && !ClipImages.paste(svc, item.uri())) {
            Toast.makeText(svc, "이 입력칸에서 이미지를 받지 못했어요", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (!item.image) {
            if (textSink != null) return textSink.test(item.value);
            InputConnection ic = svc.getCurrentInputConnection();
            if (ic == null) return false;
            ic.finishComposingText();
            return ic.commitText(item.value, 1);
        }
        return true;
    }

    /** Ext.pasteLatestClip */
    boolean pasteChip() {
        if (chip() == null) return false;
        if (chipImage != null) return paste(chipImage);
        else if (latestClip != null) return paste(new MixedClips.Item(latestClip, false, primaryTime));
        return false;
    }

    /** Ext.onToolClip panel part; the host sizes it to the keyboard and toggles it. */
    View createPanel(Runnable close) {
        if (!usable() && !selectionToolbar) return null;
        if (usable()) {
            AutoScreenshots.refresh(svc);
            readPrimaryClip();
        }
        ClipPanel panel = new ClipPanel(svc, cBg(), cText(), cKey(), new ClipPanel.Host() {
            public boolean accepts(MixedClips.Item item) {
                return usable() && (!item.image || acceptsImage(item));
            }
            public void paste(MixedClips.Item item) {
                if (ImageClipboardController.this.paste(item)) close.run();
            }
            public void edit(MixedClips.Item item) {
                if ((usable() || selectionToolbar) && item.image && SketchPhotoActivity.edit(svc, item.uri())) close.run();
            }
        });
        panel.setPadding(dp(4), 0, dp(4), 0);
        panel.open();
        clipPanel = new WeakReference<>(panel);
        return panel;
    }

    // ---------------------------------------------------------------- Ext sketch

    private final class SketchEditor {
        final InputMethodService owner;
        final EditorInfo info;
        final InputConnection connection;
        final long session;

        SketchEditor(InputMethodService owner) {
            this.owner = owner;
            info = owner.getCurrentInputEditorInfo();
            connection = owner.getCurrentInputConnection();
            session = sketchSession;
        }

        boolean isCurrent() {
            return !destroyed && owner == svc && session == sketchSession && info != null && connection != null
                    && info == owner.getCurrentInputEditorInfo()
                    && connection == owner.getCurrentInputConnection();
        }
    }

    boolean sketchOpen() { return sketchEditor != null; }

    /** Ext.onToolSketch opening branch. The host attaches the view (addView(view) keeps its height). */
    View createSketchPanel(Runnable close, int keyboardHeight) {
        if (sketchSaving || !usable()) return null;
        if (sketchEditor != null) closeSketch();
        SketchEditor target = new SketchEditor(svc);
        if (!target.isCurrent()) return null;
        sketchEditor = target;
        sketchClose = close;
        sketchPanel = new SketchPanel(svc, cBg(), cKey(), cText(), toolFill(),
                this::closeSketch, btn(svc, "완료", 14, toolFill(), this::saveSketch),
                () -> { if (usable() && SketchPhotoActivity.openCamera(svc, keyboardHeight)) closeSketch(); },
                () -> { if (usable() && SketchPhotoActivity.openGallery(svc, keyboardHeight)) closeSketch(); });
        sketchPanel.setPadding(dp(4), dp(4), dp(6), dp(4));
        sketchPanel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) {
                if (sketchPanel != view || sketchEditor != target) return;
                // The host already removed the panel when switching tools.
                sketchSession++;
                dismissSketch();
                sketchPanel = null;
                sketchClose = null;
            }
        });
        sketchPanel.openAtHeight(keyboardHeight);
        return sketchPanel;
    }

    private void dismissSketch() {
        if (sketchPanel != null) sketchPanel.reset();
        sketchEditor = null;
    }

    private void closeSketch() {
        dismissSketch();
        Runnable close = sketchClose;
        sketchClose = null;
        sketchPanel = null;
        if (close != null) close.run();
    }

    /** Ext.invalidateSketchEditor */
    void invalidateSketch() {
        sketchSession++;
        if (sketchEditor != null) closeSketch();
    }

    private void saveSketch() {
        SketchEditor target = sketchEditor;
        if (sketchSaving || target == null) return;
        if (!target.isCurrent()) { closeSketch(); return; }
        SketchPanel.Drawing drawing = sketchPanel.takeDrawing();
        if (drawing == null) return;
        sketchSaving = true;
        Context context = target.owner.getApplicationContext();
        long historyToken = MixedClips.beginSketch(context);
        sketchExports.execute(() -> {
            Uri result = renderSketch(context, drawing);
            H.post(() -> finishSketch(context, target, historyToken, result));
        });
    }

    static Uri renderSketch(Context context, SketchPanel.Drawing drawing) {
        Bitmap bitmap = null;
        try {
            bitmap = drawing.render();
            return ClipImages.storeSketch(context, bitmap);
        } catch (java.io.IOException | RuntimeException | OutOfMemoryError ex) {
            android.util.Log.w("TTClip", "Sketch PNG unavailable", ex);
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    private void finishSketch(Context context, SketchEditor target, long historyToken, Uri uri) {
        sketchSaving = false;
        if (uri == null) {
            if (sketchEditor == target) sketchPanel.resumeAfterFailure();
            Toast.makeText(context, "스케치를 저장하지 못했어요", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean published = publishSketch(context, uri, historyToken);
        if (!published) Toast.makeText(context, "스케치를 클립보드에 복사하지 못했어요", Toast.LENGTH_SHORT).show();
        if (published && target.isCurrent()) ClipImages.paste(context, uri, target.info, target.connection);
        if (sketchEditor == target) closeSketch();
    }

    static boolean publishSketch(Context context, Uri uri, long historyToken) {
        boolean published = false;
        try {
            context.getSystemService(ClipboardManager.class).setPrimaryClip(
                    new ClipData(MixedClips.SKETCH_LABEL, new String[]{"image/png"}, new ClipData.Item(uri)));
            published = true;
        } catch (RuntimeException ex) {
            android.util.Log.w("TTClip", "Sketch clipboard unavailable", ex);
        }
        MixedClips.finishSketch(context, uri, published, historyToken);
        return published;
    }

    // ---------------------------------------------------------------- Ext view helpers / colours

    private boolean dark() { return KeyboardOptions.isDark(svc) || KeyboardOptions.highContrast(svc); }
    // Ext read cBg/cText/cKey/cPressed/cAccent from the keyboard; these are KeyboardPanel.palette values.
    private int cBg() { return KeyboardOptions.highContrast(svc) ? 0xff000000 : dark() ? 0xff211f2a : 0xffe9e8ef; }
    private int cText() { return dark() ? 0xfffcfaff : 0xff211f2b; }
    private int cKey() { return KeyboardOptions.highContrast(svc) ? 0xff151515 : dark() ? 0xff393640 : 0xffffffff; }
    private int cPressed() { return KeyboardOptions.highContrast(svc) ? 0xff242424 : dark() ? 0xff484350 : 0xffd5d1df; }
    private int cAccent() { return KeyboardOptions.highContrast(svc) ? 0xffffdf75 : dark() ? 0xffd0bcff : 0xff51409d; }
    private int toolFill() { return KeyboardOptions.highContrast(svc) ? 0xff393939 : dark() ? 0xff564571 : 0xffe1d8f5; }

    private int dp(int value) { return Math.round(value * svc.getResources().getDisplayMetrics().density); }

    private GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(6));
        return d;
    }

    private StateListDrawable bg(int normal) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(cPressed()));
        sl.addState(new int[]{android.R.attr.state_selected}, shape(cAccent()));
        sl.addState(new int[0], shape(normal));
        return sl;
    }

    private static void tick(View v) {
        v.performHapticFeedback(3 /* KEYBOARD_TAP */);
    }

    private TextView btn(Context c, String label, float sp, int color, Runnable onTap) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(cText());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setBackground(bg(color));
        t.setSingleLine(true);
        t.setClickable(true);
        noFocus(t);
        t.setOnClickListener(v -> { tick(v); onTap.run(); });
        return t;
    }

    private static void noFocus(View v) {
        v.setFocusable(false);
        v.setFocusableInTouchMode(false);
        v.setDefaultFocusHighlightEnabled(false);
    }
}
