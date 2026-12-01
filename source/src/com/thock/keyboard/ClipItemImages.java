package com.thock.keyboard;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Process;
import android.text.Html;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.util.Base64;
import android.util.Base64InputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;

/** Image representations supplied by note editors and Android share intents. */
final class ClipItemImages {
    static LinkedHashSet<Uri> sources(Context c, ClipData.Item item, boolean declaresHtml) {
        LinkedHashSet<Uri> result = new LinkedHashSet<>();
        addDirect(result, item.getUri());
        Intent intent = item.getIntent();
        if (intent != null) {
            addGranted(c, result, intent.getData());
            ClipData nested = intent.getClipData();
            if (nested != null) for (int i = 0; i < nested.getItemCount(); i++)
                addGranted(c, result, nested.getItemAt(i).getUri());
            if (intent.hasExtra(Intent.EXTRA_STREAM)) {
                Object stream = intent.getExtras().get(Intent.EXTRA_STREAM);
                if (stream instanceof Uri) addGranted(c, result, (Uri) stream);
                if (stream instanceof List) for (Object u : (List<?>) stream)
                    if (u instanceof Uri) addGranted(c, result, (Uri) u);
            }
        }
        CharSequence text = item.getText();
        String html = item.getHtmlText();
        if (html == null && declaresHtml && text != null && text.length() <= 1024 * 1024)
            html = text.toString();
        if (html != null && html.length() <= 1024 * 1024) {
            Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT, src -> {
                addSource(c, result, src);
                return null;
            }, null);
        }
        if (text != null && text.length() <= 1024 * 1024) {
            String value = text.toString();
            if (value.startsWith("content://") || value.startsWith("data:image/"))
                addSource(c, result, value);
        }
        if (text instanceof Spanned) {
            Spanned spans = (Spanned) text;
            for (ImageSpan span : spans.getSpans(0, spans.length(), ImageSpan.class))
                addSource(c, result, span.getSource());
        }
        return result;
    }

    private static void addDirect(LinkedHashSet<Uri> result, Uri uri) {
        if (uri != null && "content".equals(uri.getScheme())) result.add(uri);
    }

    private static void addGranted(Context c, LinkedHashSet<Uri> result, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null) return;
        if (c.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            result.add(uri);
            return;
        }
        android.content.pm.ProviderInfo provider = c.getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
        if (provider != null && provider.exported && provider.readPermission == null
                && provider.pathPermissions == null && provider.applicationInfo.uid != Process.myUid())
            result.add(uri);
    }

    private static void addSource(Context c, LinkedHashSet<Uri> result, String src) {
        if (src == null || src.isEmpty()) return;
        Uri uri = Uri.parse(src);
        if (src.startsWith("data:image/") && src.length() <= 1024 * 1024) result.add(uri);
        else addGranted(c, result, uri);
    }

    static Uri copy(Context c, Uri uri) throws IOException {
        if (!"data".equals(uri.getScheme())) return ClipImages.importImage(c, uri);
        String value = uri.toString();
        int comma = value.indexOf(',');
        if (comma < 0 || comma > 100 || !value.substring(0, comma).endsWith(";base64")) return null;
        byte[] encoded = value.substring(comma + 1).getBytes(StandardCharsets.US_ASCII);
        try (Base64InputStream in = new Base64InputStream(new ByteArrayInputStream(encoded), Base64.DEFAULT)) {
            return ClipImages.storeStream(c, in);
        }
    }
}
