package com.thock.keyboard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.text.Html;
import android.view.View;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Date;
import java.util.Locale;
import java.text.SimpleDateFormat;

/** An on-demand report of the current public clipboard. Never includes copied text or URI paths. */
final class ClipboardCheck {
    static void show(View anchor) {
        Context c = anchor.getContext();
        int pad = Math.round(14 * c.getResources().getDisplayMetrics().density);
        ScrollView scroll = new ScrollView(c);
        TextView body = new TextView(c);
        body.setTextSize(15);
        body.setPadding(pad, pad, pad, pad);
        body.setTextColor(0xff212121);
        body.setBackgroundColor(0xfffafafa);
        body.setText("복사 진단 · 확인 중…");
        scroll.addView(body);
        int width = Math.min(c.getResources().getDisplayMetrics().widthPixels - pad * 2, pad * 27);
        PopupWindow popup = new PopupWindow(scroll, width, -2, false);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xfffafafa));
        popup.setElevation(pad / 2f);
        popup.setOutsideTouchable(true);
        body.setOnClickListener(v -> popup.dismiss());
        popup.showAsDropDown(anchor);
        Context app = c.getApplicationContext();
        new Thread(() -> {
            String report;
            try { report = describe(app); }
            catch (SecurityException e) { report = "시스템 클립보드 읽기 권한 없음"; }
            catch (RuntimeException e) { report = "시스템 응답 오류 · " + e.getClass().getSimpleName(); }
            String text = "복사 진단  4.0.5\n" + report;
            anchor.post(() -> {
                if (!popup.isShowing()) return;
                body.setText(text);
                scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                popup.update(anchor, width, Math.min(scroll.getMeasuredHeight(),
                        c.getResources().getDisplayMetrics().heightPixels / 2));
            });
        }, "clipboard-check").start();
    }

    private static String describe(Context c) {
        StringBuilder out = new StringBuilder("기록 ").append(new Prefs(c).getClipboard() ? "켜짐" : "꺼짐");
        ClipboardManager cb = c.getSystemService(ClipboardManager.class);
        ClipData clip = cb.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return out + "\n시스템에서 받은 항목 없음";
        ClipDescription d = clip.getDescription();
        if (d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE"))
            return out + "\n민감한 복사 항목 · 기록 제외";
        long t = d.getTimestamp();
        if (t > 0) out.append(" · 복사 ").append(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(t)));
        out.append("\n형식");
        for (int i = 0; i < Math.min(5, d.getMimeTypeCount()); i++)
            out.append(' ').append(safeType(d.getMimeType(i)));
        out.append("\n").append(MixedClips.resultFor(t));
        for (int i = 0; i < Math.min(3, clip.getItemCount()); i++) {
            ClipData.Item item = clip.getItemAt(i);
            Uri direct = item.getUri();
            out.append("\n항목 ").append(i + 1).append(" · URI ").append(kind(direct))
                    .append(" · 글 ").append(item.getText() == null ? "없음" : "있음");
            if (item.getIntent() != null) out.append(" · 인텐트");
            String html = item.getHtmlText();
            if (html == null && d.hasMimeType("text/html") && item.getText() != null
                    && item.getText().length() <= 1024 * 1024) html = item.getText().toString();
            Uri[] htmlImage = {null};
            if (html != null && html.length() <= 1024 * 1024) {
                Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT, src -> {
                    if (htmlImage[0] == null && src != null) htmlImage[0] = Uri.parse(src).normalizeScheme();
                    return null;
                }, null);
                out.append("\nHTML 그림 ").append(kind(htmlImage[0]));
            }
            java.util.Set<Uri> sources = ClipItemImages.sources(c, item, d.hasMimeType("text/html"));
            Uri src = htmlImage[0] != null ? htmlImage[0] : sources.isEmpty() ? null : sources.iterator().next();
            if (src != null) {
                out.append("\n원본 ").append(kind(src));
                if ("content".equals(src.getScheme())) {
                    String provider = ClipItemImages.providerName(src);
                    if (provider == null) {
                        out.append(src.isOpaque() ? " · 제공자 없는 content: 주소" : " · 제공자 이름 없음/형식 오류");
                        continue;
                    }
                    out.append(src.getEncodedAuthority().contains("@") ? " · 프로필 지정" : " · 일반 주소");
                    if (provider.matches("[a-zA-Z0-9_.-]{1,160}")) out.append(" · ").append(provider);
                    if (ClipImages.isOwnPackageAuthority(c, provider)) continue;
                    out.append(c.getPackageManager().resolveContentProvider(provider, 0) == null
                            ? " · 제공자 조회 안 됨" : " · 제공자 확인");
                    String type = null;
                    try { type = c.getContentResolver().getType(src); } catch (RuntimeException ignored) {}
                    out.append(" · ").append(safeType(type));
                    out.append("\n일반 읽기 ").append(probe(c, src, false));
                    out.append(" · 이미지 읽기 ").append(probe(c, src, true));
                }
            }
        }
        return out.toString();
    }

    private static String kind(Uri u) {
        if (u == null) return "없음";
        String scheme = u.getScheme();
        if ("file".equals(scheme)) return "file";
        if ("content".equals(scheme)) return "content";
        if ("data".equals(scheme)) return "data";
        return scheme == null ? "경로" : "기타";
    }

    private static String safeType(String type) {
        return type != null && type.matches("[a-zA-Z0-9!#$&^_.+*/-]{1,90}") ? type : "미상";
    }

    private static String probe(Context c, Uri uri, boolean typed) {
        try (AssetFileDescriptor fd = typed ? c.getContentResolver().openTypedAssetFileDescriptor(uri, "image/*", null)
                : c.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (fd == null) return "없음";
            if (fd.getLength() > ClipImages.MAX_BYTES) return "16 MiB 초과";
            try (InputStream in = fd.createInputStream()) {
                byte[] b = new byte[16];
                int n = 0, count;
                while (n < b.length && (count = in.read(b, n, b.length - n)) > 0) n += count;
                String ext = ClipImages.sniff(b, n);
                if (ext != null) return ext;
                if (n >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4) return "ZIP";
                return n == 0 ? "빈 파일" : "기타 데이터";
            }
        } catch (SecurityException e) { return "권한 거절"; }
        catch (Exception e) { return "열기 실패"; }
    }
}
