package com.thock.keyboard;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Run on the disposable keyboard emulator with the installed settings activity. */
public class LearnedSettingsDeviceTest extends Instrumentation {
    private Activity activity;
    private final Map<String, Long> saved = new HashMap<>();
    private boolean seeded;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private static void require(boolean ok, String msg) { if (!ok) throw new AssertionError(msg); }

    private void collect(View view, String label, List<TextView> result) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText()))
            result.add((TextView) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), label, result);
        }
    }

    private List<TextView> find(String label) {
        List<TextView> result = new ArrayList<>();
        collect(activity.getWindow().getDecorView(), label, result);
        return result;
    }

    private void click(String label) {
        View item = find(label).get(0);
        while (!item.isClickable()) item = (View) item.getParent();
        require(item.performClick(), label);
    }

    private void dialog(String label) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < deadline) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(label)) {
                if ("android.widget.Button".contentEquals(n.getClassName()) && label.contentEquals(n.getText())
                        && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    waitForIdleSync();
                    return;
                }
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Missing confirmation button " + label);
    }

    private void ui(Runnable step) {
        Throwable[] failed = new Throwable[1];
        runOnMainSync(() -> { try { step.run(); } catch (Throwable e) { failed[0] = e; } });
        if (failed[0] != null) throw new AssertionError(failed[0]);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            activity = startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            ui(() -> {
                saved.putAll(Typo.learned);
                seeded = true;
                Typo.learned.clear();
                for (int i = 0; i < 25; i++) Typo.addPair(null, "오타" + i, "교정" + i);
                Typo.addPair(null, "오타0", "교정0");
                click("오타 제안 · 자동 교정");
                click("자동 학습한 오타");
                require(find("자동 교정 등록").size() == 10, "preview limit");
                EditText search = (EditText) find("").stream().filter(v -> v instanceof EditText)
                        .findFirst().get();
                search.setText("교정24");
                require(find("자동 교정 등록").size() == 1, "search outside preview");
                click("1번 교정 모두 지우기");
            });
            dialog("취소");
            ui(() -> {
                require(Typo.learned.size() == 25, "cancel removed data");
                click("1번 교정 모두 지우기");
            });
            dialog("지우기");
            ui(() -> {
                require(Typo.learned.size() == 1 && Typo.learned.get("오타0\t교정0") == 2, "remove singles");
                require(find("자동 교정 등록").isEmpty(), "filtered view is stale");
                click("모든 목록 지우기");
            });
            dialog("지우기");
            ui(() -> {
                require(Typo.learned.isEmpty(), "clear all");
                String json = activity.getSharedPreferences("thock_ext", 0).getString("typo_learned", "");
                require("{}".equals(json), "cleared counts not persisted");
            });
            result.putString("result", "PASS: preview 10, search hidden entry, cancel, clear all singles under filter, clear and persist all");
            code = Activity.RESULT_OK;
        } catch (Throwable e) {
            result.putString("failure", android.util.Log.getStackTraceString(e));
        } finally {
            if (seeded) ui(() -> {
                Typo.learned.clear();
                Typo.learned.putAll(saved);
                Typo.saveData(activity);
                activity.finish();
            });
        }
        finish(code, result);
    }
}
