package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** User-selected photos open here so editing can outlive the current IME connection. */
public final class SketchPhotoActivity extends Activity {
    private static final String CAMERA = "camera", GALLERY = "gallery", CLIPBOARD = "clipboard";
    private static final String STATE_SOURCE = "source", STATE_CAPTURE = "capture";
    private static final int CAPTURE = 1, PICK = 2;
    // Keeps the decoded photo and lossless export within the clipboard's image size limit.
    private static final int MAX_EDGE = 1920;
    private static final Executor decoder = Executors.newSingleThreadExecutor();

    private Uri source, capture;
    private SketchPanel panel;
    private LinearLayout shell;
    private KeyboardPanel toolbar;
    private ClipPanel clipboard;
    private int paper, surface, ink;
    private Bitmap photo;
    private boolean saving, loadingPhoto, choosingPhoto;
    private MixedClips.Item chipItem;
    private final Runnable historyChanged = () -> {
        if (clipboard != null) clipboard.refresh();
        if (toolbar != null) updateClipboardChip();
    };

    static boolean openCamera(Context context, int keyHeight) { return start(context, CAMERA, null, keyHeight); }
    static boolean openGallery(Context context, int keyHeight) { return start(context, GALLERY, null, keyHeight); }
    static boolean edit(Context context, Uri uri) { return start(context, CLIPBOARD, uri, 0); }

    private static boolean start(Context context, String action, Uri uri, int keyHeight) {
        Intent intent = new Intent(context, SketchPhotoActivity.class).setAction(action)
                .setData(uri).putExtra("keyHeight", keyHeight).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException ex) {
            Toast.makeText(context, "사진 편집을 열지 못했어요", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView loading = new TextView(this);
        loading.setText("사진을 여는 중…");
        loading.setGravity(Gravity.CENTER);
        setContentView(loading);
        if (state != null) {
            source = state.getParcelable(STATE_SOURCE);
            capture = state.getParcelable(STATE_CAPTURE);
            choosingPhoto = state.getBoolean("choosingPhoto");
            if (source != null) load(source);
            return;
        }

        String action = getIntent().getAction();
        if (CAMERA.equals(action) || GALLERY.equals(action)) {
            requestPhoto(CAMERA.equals(action));
        } else if (CLIPBOARD.equals(action) && ClipImages.exists(this, getIntent().getData())) {
            load(getIntent().getData());
        } else {
            unavailable("편집할 이미지를 찾지 못했어요");
        }
    }

    private void requestPhoto(boolean camera) {
        if (saving || loadingPhoto || choosingPhoto) return;
        choosingPhoto = true;
        try {
            if (!camera) {
                pickPhoto();
                return;
            }
            capture = SketchCaptureProvider.create(this);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT, capture)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("스케치 촬영", capture));
            startActivityForResult(intent, CAPTURE);
        } catch (IOException | ActivityNotFoundException | SecurityException ex) {
            choosingPhoto = false;
            SketchCaptureProvider.discard(this, capture);
            capture = null;
            unavailable(camera ? "카메라를 열지 못했어요" : "사진 선택을 열지 못했어요");
        }
    }

    private void pickPhoto() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK);
                return;
            } catch (ActivityNotFoundException unavailable) {
                // Use the system document picker on builds without a photo picker.
            }
        }
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CAPTURE && request != PICK) return;
        choosingPhoto = false;
        Uri uri = request == CAPTURE ? capture : data == null ? null : data.getData();
        capture = null;
        if (result != RESULT_OK) {
            if (request == CAPTURE) SketchCaptureProvider.discard(this, uri);
            if (panel == null && !loadingPhoto) finish();
            return;
        }
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            unavailable("사진을 가져오지 못했어요");
            return;
        }
        load(uri);
    }

    private void load(Uri uri) {
        loadingPhoto = true;
        ContentResolver resolver = getContentResolver();
        decoder.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = decode(resolver, uri);
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                android.util.Log.w("TTSketch", "Selected image unavailable: " + ex.getClass().getSimpleName());
            }
            Bitmap result = bitmap;
            runOnUiThread(() -> {
                loadingPhoto = false;
                if (isFinishing() || isDestroyed()) {
                    if (result != null) result.recycle();
                    if (isFinishing()) SketchCaptureProvider.discard(this, uri);
                } else if (result == null) {
                    if (!uri.equals(source)) SketchCaptureProvider.discard(this, uri);
                    unavailable("사진을 열지 못했어요");
                } else {
                    if (!uri.equals(source)) SketchCaptureProvider.discard(this, source);
                    source = uri;
                    openEditor(result);
                }
            });
        });
    }

    private static Bitmap decode(ContentResolver resolver, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
                    int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                    float scale = Math.min(1f, MAX_EDGE / (float) Math.max(width, height));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                });
            } catch (IOException | UnsupportedOperationException ex) {
                // Some photo providers are readable as streams but cannot supply an image descriptor.
                android.util.Log.d("TTSketch", "Decoding the selected photo as a stream");
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        int edge = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > MAX_EDGE * 3 / 2) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream input = resolver.openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(input, null, options);
        }
        return bitmap == null ? null : orientAndScale(resolver, uri, bitmap);
    }

    private static Bitmap orientAndScale(ContentResolver resolver, Uri uri, Bitmap bitmap) {
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input != null) orientation = new ExifInterface(input)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException ignored) {
            // Some formats have no EXIF metadata.
        }
        Matrix transform = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: transform.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: transform.setRotate(90); transform.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: transform.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: transform.setRotate(270); transform.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: transform.setRotate(270); break;
            default: break;
        }
        float scale = Math.min(1f, MAX_EDGE / (float) Math.max(bitmap.getWidth(), bitmap.getHeight()));
        transform.postScale(scale, scale);
        if (transform.isIdentity()) return bitmap;
        Bitmap result = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
        if (result != bitmap) bitmap.recycle();
        return result;
    }

    private void openEditor(Bitmap image) {
        Bitmap previous = photo;
        photo = image;
        boolean contrast = KeyboardOptions.highContrast(this), dark = KeyboardOptions.isDark(this);
        paper = contrast ? 0xff000000 : dark ? 0xff211f2a : 0xffe9e8ef;
        surface = contrast ? 0xff151515 : dark ? 0xff393640 : 0xffffffff;
        ink = contrast || dark ? 0xfffcfaff : 0xff211f2b;
        int fill = contrast ? 0xff393939 : dark ? 0xff564571 : 0xffe1d8f5;
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        int systemBars = 0;
        if (!contrast && !dark) {
            systemBars = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(systemBars);
        TextView done = new TextView(this);
        done.setText("완료");
        done.setTextColor(ink);
        done.setGravity(Gravity.CENTER);
        done.setTextSize(15);
        GradientDrawable face = new GradientDrawable();
        face.setColor(fill);
        face.setCornerRadius(Math.round(7 * getResources().getDisplayMetrics().density));
        done.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), face, null));
        done.setOnClickListener(v -> save());
        panel = new SketchPanel(this, paper, surface, ink, fill,
                this::finish, done, () -> requestPhoto(true), () -> requestPhoto(false));
        panel.setPadding(dp(4), dp(4), dp(6), dp(4));
        toolbar = new KeyboardPanel(this, this::toolbarAction);
        toolbar.showSketchToolbar();
        clipboard = null;
        shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        shell.addView(panel, new LinearLayout.LayoutParams(-1, -1));
        panel.showPhoto(image, compactHeight());
        FrameLayout screen = new FrameLayout(this);
        screen.addView(shell, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(screen);
        if (previous != null) previous.recycle();
        updateClipboardChip();
    }

    private void toolbarAction(String action) {
        if (saving || loadingPhoto || choosingPhoto) return;
        switch (action) {
            case "@pasteclip":
                MixedClips.Item recent = chipItem;
                if (recent != null) {
                    hideClipboard();
                    load(recent.uri());
                }
                break;
            case "@clipboard":
                if (clipboard == null) showClipboard(); else hideClipboard();
                break;
            case "@tool:sketch":
                if (clipboard == null) finish(); else hideClipboard();
                break;
            case "@settings":
                startActivity(new Intent(this, SettingsActivity.class));
                break;
            default: break;
        }
    }

    private void updateClipboardChip() {
        java.util.List<MixedClips.Item> items = MixedClips.items(this);
        MixedClips.Item item = items.isEmpty() || !items.get(0).image ? null : items.get(0);
        chipItem = item;
        if (item == null) {
            toolbar.setClipboardChip(null);
            return;
        }
        KeyboardPanel bar = toolbar;
        bar.setClipboardChip(new ImageClipboardController.Chip("붙여넣기", null, true));
        MixedClips.preview(this, item, dp(20), dp(20), preview -> {
            if (bar == toolbar && item == chipItem && !isDestroyed()) {
                bar.setClipboardChip(new ImageClipboardController.Chip("붙여넣기", preview, true));
            }
        });
    }

    private void showClipboard() {
        clipboard = new ClipPanel(this, paper, ink, surface, new ClipPanel.Host() {
            public boolean accepts(MixedClips.Item item) { return item.image; }
            public void paste(MixedClips.Item item) { edit(item); }
            public void edit(MixedClips.Item item) {
                if (!item.image || loadingPhoto) return;
                hideClipboard();
                load(item.uri());
            }
        });
        clipboard.open();
        panel.setVisibility(View.GONE);
        shell.addView(clipboard, new LinearLayout.LayoutParams(-1, panel.getLayoutParams().height));
        toolbar.markSketchToolbar(true);
    }

    private void hideClipboard() {
        if (clipboard == null) return;
        shell.removeView(clipboard);
        clipboard = null;
        panel.setVisibility(View.VISIBLE);
        toolbar.markSketchToolbar(false);
        updateClipboardChip();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private int compactHeight() {
        int height = getIntent().getIntExtra("keyHeight", 0);
        int screen = getResources().getConfiguration().screenHeightDp;
        return Math.min(height > 0 ? height : dp(245), screen > 0 ? dp(screen * 3 / 5) : dp(245));
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (panel != null) {
            panel.setCompactHeight(compactHeight());
            if (clipboard != null) {
                android.view.ViewGroup.LayoutParams bounds = clipboard.getLayoutParams();
                bounds.height = panel.getLayoutParams().height;
                clipboard.setLayoutParams(bounds);
            }
        }
    }

    private void save() {
        if (loadingPhoto || choosingPhoto) return;
        SketchPanel.Drawing drawing = panel.takeDrawing();
        if (drawing == null) return;
        saving = true;
        Context app = getApplicationContext();
        long token = MixedClips.beginSketch(app);
        ImageClipboardController.sketchExports.execute(() -> {
            Uri result = ImageClipboardController.renderSketch(app, drawing);
            runOnUiThread(() -> finishSave(app, token, result));
        });
    }

    private void finishSave(Context app, long token, Uri result) {
        saving = false;
        if (isDestroyed() && photo != null) {
            photo.recycle();
            photo = null;
        }
        if (result == null) {
            if (!isDestroyed()) {
                panel.resumeAfterFailure();
                Toast.makeText(this, "편집한 사진을 저장하지 못했어요", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        boolean published = ImageClipboardController.publishSketch(app, result, token);
        if (isDestroyed()) return;
        if (!published && !MixedClips.contains(app, result)) {
            panel.resumeAfterFailure();
            Toast.makeText(this, "편집한 사진을 저장하지 못했어요", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!published) Toast.makeText(this, "편집한 사진을 클립보드 기록에 저장했어요", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void unavailable(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        if (panel == null) finish();
    }

    @Override public void onBackPressed() {
        if (saving) return;
        if (clipboard != null) hideClipboard(); else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelable(STATE_SOURCE, source);
        state.putParcelable(STATE_CAPTURE, capture);
        state.putBoolean("choosingPhoto", choosingPhoto);
    }

    @Override protected void onStart() {
        super.onStart();
        MixedClips.listen(historyChanged);
        if (toolbar != null) historyChanged.run();
    }

    @Override protected void onStop() {
        MixedClips.unlisten(historyChanged);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) {
            SketchCaptureProvider.discard(this, capture);
            SketchCaptureProvider.discard(this, source);
        }
        if (photo != null && !saving) photo.recycle();
        super.onDestroy();
    }
}
