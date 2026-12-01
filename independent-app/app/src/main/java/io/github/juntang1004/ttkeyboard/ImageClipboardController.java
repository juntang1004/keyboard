package io.github.juntang1004.ttkeyboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import java.lang.ref.WeakReference;
import java.util.List;

/** Clipboard events remain observable by the selected IME after its keyboard is hidden. */
final class ImageClipboardController {
    private final InputMethodService service;
    private final ClipboardManager clipboard;
    private final SharedPreferences settings;
    private Runnable listener;
    private boolean visible;
    private boolean registered;
    private boolean retryOnShow;
    private long primaryTime;
    private boolean primaryImage;
    private boolean sensitivePrimary;
    private long primarySequence;
    private boolean allowedEditor;
    private volatile long generation;
    private boolean destroyed;
    private WeakReference<ImageClipboardPanel> panel = new WeakReference<>(null);

    private final Runnable historyChanged = this::changed;
    private final ClipboardManager.OnPrimaryClipChangedListener primaryChanged = this::observe;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceChanged = (prefs, key) -> {
        if (ImageClipboardSettings.ENABLED.equals(key)) {
            syncListener();
            changed();
        }
    };

    ImageClipboardController(InputMethodService service) {
        this.service = service;
        clipboard = service.getSystemService(ClipboardManager.class);
        settings = ImageClipboardSettings.prefs(service);
        settings.registerOnSharedPreferenceChangeListener(preferenceChanged);
        MixedClips.listen(historyChanged);
        ImageClipboardSettings.refresh(service);
    }

    void setOnChangedListener(Runnable changed) { listener = changed; }

    void setEditor(EditorInfo info) {
        boolean allowed = info != null && EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions);
        if (allowedEditor != allowed) generation++;
        allowedEditor = allowed;
        if (!allowed) { primarySequence++; primaryImage = false; }
        ImageClipboardSettings.setEditorBlocked(service, !allowed);
        syncListener();
        changed();
    }

    void setActive(boolean active) {
        visible = active;
        if (active && registered && retryOnShow) recoverLatest();
        changed();
    }

    void finishEditor() {
        visible = false;
        if (ImageClipboardSettings.editorBlocked(service)) {
            generation++;
            ImageClipboardSettings.setEditorBlocked(service, false);
        }
        allowedEditor = true;
        syncListener();
        changed();
    }

    private void syncListener() {
        boolean needed = !destroyed && allowedEditor && ImageClipboardSettings.enabled(service);
        if (needed == registered || clipboard == null) return;
        generation++;
        if (needed) clipboard.addPrimaryClipChangedListener(primaryChanged);
        else clipboard.removePrimaryClipChangedListener(primaryChanged);
        registered = needed;
        if (needed) recoverLatest();
    }

    private void recoverLatest() {
        retryOnShow = false;
        try {
            android.content.ClipDescription description = clipboard.getPrimaryClipDescription();
            if (description == null) {
                retryOnShow = true;
                primaryImage = false;
                sensitivePrimary = false;
                primaryTime = 0;
                return;
            }
            long floor = ImageClipboardSettings.recoveryFloor(service);
            primaryTime = description.getTimestamp();
            sensitivePrimary = MixedClips.sensitive(description);
            primaryImage = !sensitivePrimary && ImageClipboardSettings.wasPrimaryImage(service, primaryTime);
            if (sensitivePrimary || primaryTime <= floor) return;
            ClipData current = clipboard.getPrimaryClip();
            if (current == null) { retryOnShow = true; return; }
            if (current.getDescription().getTimestamp() <= floor) return;
            inspect(current);
        } catch (RuntimeException unavailable) { retryOnShow = true; }
    }

    private void observe() {
        if (!registered || !allowedEditor || !ImageClipboardSettings.enabled(service)) return;
        try {
            android.content.ClipDescription description = clipboard.getPrimaryClipDescription();
            primarySequence++;
            primaryImage = false;
            primaryTime = description == null || description.getTimestamp() <= 0
                    ? System.currentTimeMillis() : description.getTimestamp();
            sensitivePrimary = description != null && MixedClips.sensitive(description);
            changed();
            if (description == null || sensitivePrimary) return;
            ClipData clip = clipboard.getPrimaryClip();
            if (clip != null) inspect(clip);
        } catch (RuntimeException unavailable) { /* Focus or the temporary read grant changed. */ }
    }

    private void inspect(ClipData clip) {
        long sequence = ++primarySequence;
        long token = generation;
        sensitivePrimary = MixedClips.sensitive(clip.getDescription());
        if (sensitivePrimary) { primaryImage = false; changed(); return; }
        long timestamp = clip.getDescription().getTimestamp();
        if (timestamp > 0) primaryTime = timestamp;
        MixedClips.observe(service, clip, () -> token == generation, recorded -> {
            if (sequence == primarySequence && token == generation) {
                primaryImage = recorded;
                changed();
            }
        });
    }

    private boolean usable() {
        EditorInfo info = service.getCurrentInputEditorInfo();
        return visible && !destroyed && allowedEditor && info != null
                && EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions);
    }

    boolean canPaste(Uri uri) {
        return usable() && ImageClipboardSettings.enabled(service) && MixedClips.contains(service, uri)
                && ClipImages.accepts(service.getCurrentInputEditorInfo(), ClipImages.mime(uri));
    }

    boolean paste(Uri uri) { return canPaste(uri) && ClipImages.paste(service, uri); }

    Uri latest() {
        if (!usable() || !ImageClipboardSettings.enabled(service)) return null;
        List<MixedClips.Item> items = MixedClips.items(service);
        if (items.isEmpty()) return null;
        MixedClips.Item first = items.get(0);
        if (sensitivePrimary || first.time < primaryTime || !first.screenshot && !primaryImage) return null;
        Uri uri = first.uri;
        return canPaste(uri) ? uri : null;
    }

    Bitmap latestThumbnail() { return MixedClips.thumbnail(service, latest()); }

    View createPanel(Runnable close) {
        ImageClipboardPanel view = new ImageClipboardPanel(service, this, close);
        panel = new WeakReference<>(view);
        return view;
    }

    boolean showHistory() { return usable() && ImageClipboardSettings.enabled(service); }

    private void changed() {
        if (destroyed) return;
        if (listener != null) listener.run();
        ImageClipboardPanel current = panel.get();
        if (current != null && current.isAttachedToWindow()) current.refresh();
    }

    void destroy() {
        destroyed = true;
        generation++;
        syncListener();
        ImageClipboardSettings.setEditorBlocked(service, false);
        MixedClips.unlisten(historyChanged);
        settings.unregisterOnSharedPreferenceChangeListener(preferenceChanged);
        listener = null;
        panel.clear();
    }
}
