package com.thock.keyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.io.FileInputStream;
import java.lang.reflect.Proxy;
import java.util.Arrays;

/** End-to-end boundary processing with a fake editor; Android timing is stubbed by the test runner. */
public class BoundaryBatchTest {
    static StringBuilder doc = new StringBuilder();
    static int cursor = -1; // -1 means the end of the fake editor
    static void eq(String label, Object got, Object expected) {
        if (!expected.equals(got)) throw new AssertionError(label + ": " + got + " != " + expected);
    }
    public static void main(String[] args) throws Exception {
        Typo.readLm(new FileInputStream(args[0]));
        EditorInfo info = new EditorInfo(); info.inputType = InputType.TYPE_CLASS_TEXT;
        InputConnection ic = (InputConnection) Proxy.newProxyInstance(BoundaryBatchTest.class.getClassLoader(), new Class<?>[]{InputConnection.class}, (p, m, a) -> {
            int pos = cursor < 0 ? doc.length() : cursor;
            switch (m.getName()) {
                case "getTextBeforeCursor": return doc.substring(Math.max(0, pos - (Integer) a[0]), pos);
                case "deleteSurroundingText":
                    int start = Math.max(0, pos - (Integer) a[0]);
                    doc.delete(start, Math.min(doc.length(), pos + (Integer) a[1]));
                    if (cursor >= 0) cursor = start;
                    return true;
                case "commitText":
                    CharSequence text = (CharSequence) a[0]; doc.insert(pos, text);
                    if (cursor >= 0) cursor = pos + text.length();
                    return true;
                default: return m.getReturnType() == boolean.class ? true : null;
            }
        });
        Typo.Host host = new Typo.Host() {
            public InputConnection ic() { return ic; }
            public EditorInfo editor() { return info; }
            public void finishComposing() {}
            public void show(String label) {}
        };
        Typo.rules.clear(); Typo.ruleStats.clear(); Typo.log.clear();
        Typo.rules.put("고ㅓ", "과"); Typo.rules.put("하규", "학"); Typo.rules.put("시류", "실");
        doc.append("고ㅓ하규교시류");
        Typo.beforeBoundary(host, null, true);
        eq("three fixes", doc.toString(), "과학교실");
        for (String key : Arrays.asList("고ㅓ", "하규", "시류")) eq("rule hit " + key, Typo.ruleStats.total(key), 1);
        doc.append(' ');
        eq("undo", Typo.undo(host, null), true);
        eq("all fixes undone together", doc.toString(), "고ㅓ하규교시류 ");

        // Earlier words must not be silently changed when correcting the latest word.
        Typo.rules.clear(); Typo.rules.put("고ㅓ", "과"); Typo.ruleStats.clear(); Typo.log.clear();
        doc.setLength(0); doc.append("고ㅓ 이전 고ㅓ");
        Typo.beforeBoundary(host, null, false);
        eq("only current word", doc.toString(), "고ㅓ 이전 과");

        // Space/ㅜ mistake and a manually registered rule in the same boundary.
        Typo.rules.clear(); Typo.rules.put("가기", "가요"); Typo.log.clear();
        String keys = "ㅈㅏㅇㄱㅗㄱㅠㄱㅏㄱㅣ";
        for (char ch : keys.toCharArray()) Typo.log.add(new Typo.Stroke(ch, String.valueOf(ch), ch == 'ㅠ' ? 6f : Float.NaN, ch == 'ㅠ' ? 2.95f : Float.NaN));
        doc.setLength(0); doc.append(Typo.compose(keys.toCharArray(), 0, keys.length()));
        Typo.autoUU = true;
        Typo.beforeBoundary(host, null, true);
        eq("space typo and rule", doc.toString(), "장곡 가요");
        doc.append(' '); eq("mixed undo", Typo.undo(host, null), true);
        eq("mixed undo text", doc.toString(), "장고규가기 ");

        Typo.rules.clear(); Typo.log.clear();
        for (char ch : keys.toCharArray()) Typo.log.add(new Typo.Stroke(ch, String.valueOf(ch), ch == 'ㅠ' ? 6f : Float.NaN, ch == 'ㅠ' ? 2.95f : Float.NaN));
        doc.setLength(0); doc.append(Typo.compose(keys.toCharArray(), 0, keys.length()));
        Typo.autoUU = false; Typo.auto = false;
        Typo.beforeBoundary(host, null, true);
        eq("disabled automatic correction", doc.toString(), "장고규가기");
        Typo.autoUU = true;

        Typo.rules.clear(); Typo.log.clear();
        String twice = keys + " " + keys;
        for (char ch : twice.toCharArray()) Typo.log.add(new Typo.Stroke(ch, ch == ' ' ? "SP" : String.valueOf(ch), ch == 'ㅠ' ? 6f : Float.NaN, ch == 'ㅠ' ? 2.95f : Float.NaN));
        doc.setLength(0); doc.append(Typo.compose(twice.toCharArray(), 0, twice.length()));
        Typo.beforeBoundary(host, null, true);
        eq("two space typos", doc.toString(), "장곡 가기 장곡 가기");
        doc.append(' '); eq("two space fixes undo", Typo.undo(host, null), true);
        eq("two space fixes undo text", doc.toString(), "장고규가기 장고규가기 ");

        // The first pair is registered; the two extra ㅠ keys must be detected.
        Typo.rules.clear(); Typo.rules.put("고ㅓ", "과"); Typo.ruleStats.clear(); Typo.log.clear();
        String extraVowels = "ㄱㅗㅓㅎㅏㄱㅠㄱㅛㅅㅣㄹㅠ";
        for (char ch : extraVowels.toCharArray()) Typo.log.add(new Typo.Stroke(ch, String.valueOf(ch), ch == 'ㅠ' ? 6f : Float.NaN, ch == 'ㅠ' ? 2.95f : Float.NaN));
        doc.setLength(0); doc.append(Typo.compose(extraVowels.toCharArray(), 0, extraVowels.length()));
        eq("example input", doc.toString(), "고ㅓ하규교시류");
        Typo.beforeBoundary(host, null, true);
        eq("example typed", doc.toString(), "과학교실");
        eq("explicit rule counted", Typo.ruleStats.total("고ㅓ"), 1);
        doc.append(' '); eq("example undo", Typo.undo(host, null), true);
        eq("example undo text", doc.toString(), "고ㅓ하규교시류 ");

        Typo.log.clear(); doc.setLength(0); doc.append("고ㅓ하규교시류");
        Typo.beforeBoundary(host, null, true);
        eq("example after returning", doc.toString(), "과학교실");

        Typo.log.clear(); doc.setLength(0); doc.append("앞 고ㅓ하규교시류 뒤");
        cursor = "앞 고ㅓ하규교시류".length();
        Typo.beforeBoundary(host, null, true);
        eq("returned to middle", doc.toString(), "앞 과학교실 뒤");
        doc.insert(cursor++, ' '); eq("middle undo", Typo.undo(host, null), true);
        eq("middle undo restores full edit", doc.toString(), "앞 고ㅓ하규교시류  뒤");
        cursor = -1;

        Typo.rules.clear(); Typo.log.clear(); doc.setLength(0); doc.append("현재의시류");
        Typo.beforeBoundary(host, null, true);
        eq("normal word with one ambiguous candidate", doc.toString(), "현재의시류");
        Typo.log.clear(); doc.setLength(0); doc.append("과하규교시류");
        Typo.beforeBoundary(host, null, true);
        eq("multiple unregistered errors after returning", doc.toString(), "과학교실");
        Typo.rules.put("고ㅓ", "과"); Typo.log.clear(); doc.setLength(0); doc.append("고ㅓ하규교시류");
        Typo.autoUU = false; Typo.beforeBoundary(host, null, true);
        eq("space typo setting off", doc.toString(), "과하규교시류");
        Typo.autoUU = true;
        System.out.println("PASS");
    }
}
