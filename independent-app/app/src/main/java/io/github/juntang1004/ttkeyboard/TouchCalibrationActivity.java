package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class TouchCalibrationActivity extends Activity {
    static final String[] PROMPTS = {
            "파란 우체통에 편지를 넣어요", "작은 창문 곁에 화분이 있어요", "주말 기차표를 미리 샀어요",
            "흰 구름 아래 꽃이 펴요", "겨울 코트와 노란 우산을 챙겨요", "벽에 붙인 지도를 보고 가요",
            "맑은 호수 옆 카페에서 차를 마셔요",
            "open the window for a fresh breeze", "quick foxes jump over a garden box",
            "my favorite jacket has deep pockets", "bring warm tea for the evening walk",
            "a quiet jazz band plays by the river", "view the puzzle from a new angle",
            "write a bright note before you leave"
    };
    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String[] JUNG = {"ㅏ","ㅐ","ㅑ","ㅒ","ㅓ","ㅔ","ㅕ","ㅖ","ㅗ","ㅗㅏ","ㅗㅐ",
            "ㅗㅣ","ㅛ","ㅜ","ㅜㅓ","ㅜㅔ","ㅜㅣ","ㅠ","ㅡ","ㅡㅣ","ㅣ"};
    private static final String[] JONG = {"","ㄱ","ㄲ","ㄱㅅ","ㄴ","ㄴㅈ","ㄴㅎ","ㄷ","ㄹ","ㄹㄱ","ㄹㅁ","ㄹㅂ",
            "ㄹㅅ","ㄹㅌ","ㄹㅍ","ㄹㅎ","ㅁ","ㅂ","ㅂㅅ","ㅅ","ㅆ","ㅇ","ㅈ","ㅊ","ㅋ","ㅌ","ㅍ","ㅎ"};

    enum Screen { HOME, PRACTICE, RESULTS, DETAIL }
    private final ArrayDeque<Screen> navigation = new ArrayDeque<>();
    Screen screen = Screen.HOME;
    EditorPolicy.Page language = EditorPolicy.Page.KOREAN;
    int selected = -1, prompt;
    boolean allKeys, drawing;
    int ink, muted, paper, surface, accent, tint, error;
    LinearLayout outer, body;
    private ScrollView scroll;
    private CalibrationPractice practice;
    String restoredDraft;
    private float[] undoPolygon;
    private int scrollPosition;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            screen = Screen.valueOf(saved.getString("screen", "HOME"));
            prompt = Math.min(13, Math.max(0, saved.getInt("prompt")));
            selected = saved.getInt("key", -1);
            language = saved.getBoolean("english") ? EditorPolicy.Page.ENGLISH : EditorPolicy.Page.KOREAN;
            allKeys = saved.getBoolean("all");
            String[] stack = saved.getStringArray("stack");
            if (stack != null) for (String previous : stack) navigation.addLast(Screen.valueOf(previous));
            scrollPosition = saved.getInt("scroll", 0);
        }
        if (screen == Screen.PRACTICE && getLastNonConfigurationInstance() instanceof String) {
            restoredDraft = (String) getLastNonConfigurationInstance();
        }
        render();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen.name());
        out.putInt("prompt", prompt);
        out.putInt("key", selected);
        out.putBoolean("english", language == EditorPolicy.Page.ENGLISH);
        out.putBoolean("all", allKeys);
        out.putInt("scroll", scroll.getScrollY());
        List<String> stack = new ArrayList<>();
        for (Screen item : navigation) stack.add(item.name());
        out.putStringArray("stack", stack.toArray(new String[0]));
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return practice == null ? null : practice.draft();
    }

    @Override protected void onStart() { super.onStart(); KeyFeedback.acquire(this); }
    @Override protected void onStop() { KeyFeedback.release(); super.onStop(); }

    void open(Screen next) {
        navigation.push(screen);
        screen = next;
        scrollPosition = 0;
        drawing = false;
        undoPolygon = null;
        if (next == Screen.PRACTICE) {
            prompt = 0;
            TouchLearning.setEnabled(this, true);
        }
        render();
    }

    void endPractice() {
        if (navigation.peek() == Screen.RESULTS) navigation.pop();
        screen = Screen.RESULTS;
        selected = -1;
        scrollPosition = 0;
        render();
    }

    @Override public void onBackPressed() {
        if (drawing) { drawing = false; undoPolygon = null; refresh(); }
        else if (!navigation.isEmpty()) {
            screen = navigation.pop();
            scrollPosition = 0;
            render();
        } else super.onBackPressed();
    }

    void refresh() { scrollPosition = scroll.getScrollY(); render(); }

    void render() {
        if (practice != null) { practice.stop(); practice = null; }
        boolean dark = KeyboardOptions.isDark(this);
        paper = dark ? 0xff191620 : 0xfff7f5fb;
        surface = dark ? 0xff292532 : 0xffffffff;
        ink = dark ? 0xfffaf7ff : 0xff282333;
        muted = dark ? 0xffcec7d7 : 0xff655d71;
        accent = dark ? 0xffd6c4ff : 0xff503599;
        tint = dark ? 0xff3b304b : 0xffece5fb;
        error = dark ? 0xffffa8b6 : 0xffa31c43;
        outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(paper);
        setContentView(outer);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        outer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(18));
        scroll.addView(body);
        switch (screen) {
            case HOME: home(); break;
            case PRACTICE:
                header("따라쓰기", R.drawable.ic_test);
                practice = new CalibrationPractice(this, prompt);
                break;
            case RESULTS: results(); break;
            case DETAIL: detail(); break;
        }
        if (scrollPosition > 0) {
            final ScrollView scroller = scroll;
            int y = scrollPosition;
            scroller.post(() -> scroller.scrollTo(0, y));
        }
        scrollPosition = 0;
    }

    private void home() {
        header("터치 범위 자동 학습·수동 보정", R.drawable.tt_art_touch);
        LinearLayout controls = card();
        Switch enable = new Switch(this);
        enable.setText("터치 보정 사용");
        enable.setTextSize(18);
        enable.setTextColor(ink);
        enable.setMinHeight(dp(52));
        enable.setChecked(TouchLearning.enabled(this));
        enable.setOnCheckedChangeListener((v, on) -> TouchLearning.setEnabled(this, on));
        controls.addView(enable);
        line(controls, "저장한 인식 범위를 한글·영어 쿼티에 적용합니다.", 14, false);
        LinearLayout practiceCard = card();
        line(practiceCard, "따라쓰기", 20, true);
        line(practiceCard, "한국어 7문장과 영어 7문장을 평소 속도로 입력하세요. 시작하면 터치 보정이 켜집니다.", 15, false);
        button(practiceCard, "따라쓰기 시작", true, () -> open(Screen.PRACTICE));
        LinearLayout tools = card();
        line(tools, "내 터치 기록", 19, true);
        line(tools, "학습한 터치 " + TouchLearning.sampleCount(this) + "회", 15, false);
        button(tools, "학습 결과 보기", false, () -> open(Screen.RESULTS));
        button(tools, "터치 범위 상세 설정", false, () -> open(Screen.DETAIL));
    }

    boolean landscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private TouchHistory.Snapshot snapshot() { return TouchHistory.snapshot(this, language, landscape()); }

    private void languageChooser() {
        LinearLayout row = row(body);
        for (EditorPolicy.Page option : new EditorPolicy.Page[]{EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH}) {
            Button choice = button(row, option == EditorPolicy.Page.KOREAN ? "한국어" : "영어", language == option, () -> {
                language = option; selected = -1; drawing = false; undoPolygon = null; refresh();
            });
            choice.setSelected(language == option);
        }
    }

    private void results() {
        header("학습 결과", R.drawable.ic_statistics);
        languageChooser();
        TouchHistory.Snapshot data = snapshot();
        int[] totals = new int[TouchGeometry.COUNT], errors = new int[TouchGeometry.COUNT];
        int[] sources = new int[TouchHistory.Source.values().length];
        int wrong = 0;
        for (TouchHistory.Point point : data.points) {
            totals[point.intended]++;
            if (point.intended != point.actual) { errors[point.intended]++; wrong++; }
            sources[point.source.ordinal()]++;
        }
        LinearLayout stats = card();
        line(stats, "기록 " + data.points.size() + "회  ·  오타 " + wrong + "회 (" + percent(wrong, data.points.size()) + "%)", 19, true);
        line(stats, "따라쓰기 " + sources[TouchHistory.Source.PRACTICE.ordinal()] + "  ·  평소 타자 "
                + sources[TouchHistory.Source.NORMAL.ordinal()] + "  ·  오타 교정 " + sources[TouchHistory.Source.CORRECTION.ordinal()], 14, false);
        if (sources[TouchHistory.Source.NORMAL.ordinal()] > 0) line(stats, "평소 타자는 실제 누른 키를 의도한 키로 추정합니다.", 13, false);
        LinearLayout heat = card();
        line(heat, "터치 히트맵", 19, true);
        addMap(heat, data, false);
        line(heat, "초록 점은 맞게 누른 위치, 빨간 점은 다른 키가 눌린 위치입니다.", 14, false);
        chooser(heat);
        if (selected >= 0) {
            line(heat, label(selected) + "  ·  " + totals[selected] + "회 중 오타 " + errors[selected] + "회", 16, true);
            line(heat, confusions(data, selected), 14, false);
        }
        LinearLayout ranking = card();
        line(ranking, allKeys ? "모든 키" : "오타가 많은 키", 19, true);
        List<Integer> keys = new ArrayList<>();
        for (int i = 0; i < TouchGeometry.COUNT; i++) if (allKeys || errors[i] > 0) keys.add(i);
        keys.sort(Comparator.<Integer>comparingInt(i -> errors[i]).reversed().thenComparingInt(i -> i));
        if (keys.isEmpty()) line(ranking, "현재 기록된 오타가 없습니다.", 15, false);
        int limit = allKeys ? keys.size() : Math.min(5, keys.size());
        for (int i = 0; i < limit; i++) {
            int key = keys.get(i);
            line(ranking, label(key) + "   " + totals[key] + "회 중 오타 " + errors[key] + "회 (" + percent(errors[key], totals[key]) + "%)", 15, false);
        }
        button(ranking, allKeys ? "상위 오타만 보기" : "모든 키 보기", false, () -> { allKeys = !allKeys; refresh(); });
        recommendations(data);
        button(body, "터치 범위 상세 설정", false, () -> open(Screen.DETAIL));
        button(body, "따라쓰기 더 하기", false, () -> open(Screen.PRACTICE));
        button(body, "터치 기록 삭제", false, this::chooseDeletion);
    }

    private static int percent(int part, int total) { return total == 0 ? 0 : Math.round(100f * part / total); }

    private String confusions(TouchHistory.Snapshot data, int target) {
        int[] count = new int[TouchGeometry.COUNT];
        for (TouchHistory.Point point : data.points) if (point.intended == target && point.actual != target) count[point.actual]++;
        List<Integer> keys = new ArrayList<>();
        for (int i = 0; i < count.length; i++) if (count[i] > 0) keys.add(i);
        keys.sort(Comparator.<Integer>comparingInt(i -> count[i]).reversed());
        if (keys.isEmpty()) return "다른 키로 인식된 기록이 없습니다.";
        StringBuilder text = new StringBuilder("대신 눌린 키  ");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) text.append(" · ");
            int key = keys.get(i);
            text.append(label(key)).append(' ').append(count[key]).append("회");
        }
        return text.toString();
    }

    private void chooseDeletion() {
        String[] names = {"모든 터치 기록", "따라쓰기 기록", "평소 타자 기록", "오타 교정 기록"};
        TouchHistory.Source[] sources = {null, TouchHistory.Source.PRACTICE, TouchHistory.Source.NORMAL, TouchHistory.Source.CORRECTION};
        new AlertDialog.Builder(this).setTitle("삭제할 기록").setItems(names, (dialog, i) ->
                confirm(names[i] + "을 모든 언어와 방향에서 삭제할까요?", "삭제", () -> {
                    TouchHistory.clearPoints(this, sources[i]); refresh();
                })).setNegativeButton("취소", null).show();
    }

    private void recommendations(TouchHistory.Snapshot data) {
        LinearLayout card = card();
        line(card, "인식 범위 비교", 19, true);
        line(card, "이 화면의 기록을 각 범위에 다시 대입한 오타 수입니다.", 14, false);
        line(card, "현재 범위  " + data.errors(TouchHistory.Mode.CURRENT) + "회", 15, false);
        line(card, "추천 + 직접 그린 범위  " + data.errors(TouchHistory.Mode.RECOMMENDED_WITH_DRAWING) + "회", 15, false);
        line(card, "추천 범위만  " + data.errors(TouchHistory.Mode.RECOMMENDED_ONLY) + "회", 15, false);
        boolean ready = false;
        for (int i = 0; i < TouchGeometry.COUNT; i++) ready |= data.ready(i);
        if (!ready) line(card, "추천을 계산할 만큼 기록된 키가 없습니다.", 14, false);
        button(card, "추천 적용 · 그린 범위 유지", true, () -> apply(TouchHistory.Mode.RECOMMENDED_WITH_DRAWING)).setEnabled(ready);
        button(card, "그린 범위 삭제 후 추천 적용", false, () -> confirm("직접 그린 범위를 지우고 추천 범위를 적용할까요?", "적용",
                () -> apply(TouchHistory.Mode.RECOMMENDED_ONLY))).setEnabled(ready);
        if (selected >= 0) button(card, label(selected) + " 키만 추천 적용", false, () -> {
            if (TouchHistory.applyKey(this, language, landscape(), selected)) TouchLearning.setEnabled(this, true);
            refresh();
        }).setEnabled(data.ready(selected));
    }

    private void apply(TouchHistory.Mode mode) {
        TouchHistory.apply(this, language, landscape(), mode);
        TouchLearning.setEnabled(this, true);
        refresh();
    }

    private void detail() {
        header("터치 범위 상세 설정", R.drawable.tt_art_touch);
        languageChooser();
        TouchHistory.Snapshot data = snapshot();
        LinearLayout map = card();
        line(map, "키별 인식 범위", 19, true);
        line(map, (landscape() ? "가로" : "세로") + " 자판 · 각 키의 색은 현재 인식 범위를 나타냅니다.", 14, false);
        addMap(map, data, true);
        chooser(map);
        if (selected >= 0) {
            int current = selected;
            line(map, "초록은 맞게 누른 점, 빨강은 다른 키가 눌린 점, 파란 테두리는 이 키로 잘못 들어온 점입니다.", 13, false);
            LinearLayout edit = card();
            line(edit, label(current) + " 키 이동·크기", 18, true);
            float[] params = data.params(TouchHistory.Mode.CURRENT, current);
            adjust(edit, "좌우 이동", 0, -40, 40, params);
            adjust(edit, "상하 이동", 1, -40, 40, params);
            adjust(edit, "범위 크기", 2, 70, 140, params);
            line(map, drawing ? "지도에 이 키로 인식할 영역의 테두리를 그리세요." : "지도에서 키를 선택하거나 목록에서 고르세요.", 14, false);
            button(map, drawing ? "그리기 완료" : "직접 그리기", true, () -> { drawing = !drawing; refresh(); });
            if (drawing) {
                button(map, "마지막 그리기 되돌리기", false, () -> {
                    TouchHistory.setPolygon(this, language, landscape(), current, undoPolygon);
                    undoPolygon = null; refresh();
                }).setEnabled(undoPolygon != null);
                button(map, "선택한 키 그림 지우기", false, () -> {
                    undoPolygon = data.polygon(current);
                    TouchHistory.setPolygon(this, language, landscape(), current, new float[0]); refresh();
                });
            }
            button(edit, "선택한 키 기본값 복원", false, () -> confirm(label(current) + " 키 이동·크기와 그림을 초기화할까요?", "복원", () -> {
                TouchHistory.setParams(this, language, landscape(), current, 0, 0, 1);
                TouchHistory.setPolygon(this, language, landscape(), current, new float[0]);
                drawing = false; undoPolygon = null; refresh();
            }));
        }
        button(body, "모든 키 기본값 복원", false, () -> confirm("이 언어와 방향의 모든 키 범위를 초기화할까요?", "복원", () -> {
            TouchHistory.clearGeometry(this, language, landscape()); drawing = false; undoPolygon = null; refresh();
        }));
        recommendations(data);
    }

    private void adjust(LinearLayout parent, String title, int index, int min, int max, float[] params) {
        int value = Math.round(params[index] * 100);
        line(parent, title + "  " + value + "%", 15, true);
        android.widget.SeekBar slider = new android.widget.SeekBar(this);
        slider.setMax(max - min);
        slider.setProgress(Math.max(0, Math.min(max - min, value - min)));
        slider.setContentDescription(title);
        slider.setMinimumHeight(dp(48));
        parent.addView(slider);
        TextView valueLabel = (TextView) parent.getChildAt(parent.getChildCount() - 2);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            public void onStopTrackingTouch(android.widget.SeekBar bar) { refresh(); }
            public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                params[index] = (min + progress) / 100f;
                valueLabel.setText(title + "  " + (min + progress) + "%");
                TouchHistory.setParams(TouchCalibrationActivity.this, language, landscape(), selected, params[0], params[1], params[2]);
                if (!bar.isPressed()) bar.post(() -> { if (bar.isAttachedToWindow()) refresh(); });
            }
        });
    }

    private void addMap(LinearLayout box, TouchHistory.Snapshot data, boolean fields) {
        CalibrationMap map = new CalibrationMap(this, language, data, fields, selected, fields && drawing, new CalibrationMap.Listener() {
            public void select(int key) { selected = selected == key ? -1 : key; drawing = false; undoPolygon = null; refresh(); }
            public void draw(float[] points) {
                if (selected < 0) return;
                float[] previous = data.polygon(selected);
                undoPolygon = previous == null ? new float[0] : previous;
                TouchHistory.setPolygon(TouchCalibrationActivity.this, language, landscape(), selected, points);
                refresh();
            }
        });
        box.addView(map, new LinearLayout.LayoutParams(-1, dp(157)));
    }

    private String label(int key) {
        switch (key) {
            case TouchGeometry.SHIFT: return "시프트";
            case TouchGeometry.DELETE: return "지우기";
            case TouchGeometry.SYMBOL: return "기호";
            case TouchGeometry.LANGUAGE: return "한영 전환";
            case TouchGeometry.EMOJI: return "이모지";
            case TouchGeometry.SPACE: return "공백";
            case TouchGeometry.DOT: return "마침표";
            case TouchGeometry.ENTER: return "엔터";
            default: return TouchGeometry.label(language, key);
        }
    }

    private void chooser(LinearLayout parent) {
        button(parent, selected < 0 ? "키 선택 · 전체" : "선택한 키 · " + label(selected), false, () -> {
            String[] keys = new String[TouchGeometry.COUNT + 1];
            keys[0] = "전체 키";
            for (int i = 1; i < keys.length; i++) keys[i] = label(i - 1);
            new AlertDialog.Builder(this).setTitle("키 선택").setSingleChoiceItems(keys, selected + 1, (dialog, index) -> {
                dialog.dismiss(); selected = index - 1; drawing = false; undoPolygon = null; refresh();
            }).setNegativeButton("취소", null).show();
        });
    }

    private void confirm(String question, String yes, Runnable action) {
        new AlertDialog.Builder(this).setMessage(question).setNegativeButton("취소", null)
                .setPositiveButton(yes, (d, w) -> action.run()).show();
    }

    void header(String title, int icon) {
        setTitle(title);
        LinearLayout bar = row(body);
        Button back = button(bar, "‹", false, this::onBackPressed);
        back.setContentDescription("뒤로");
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView heading = line(bar, title, 23, true);
        heading.setPadding(dp(9), dp(5), 0, dp(5));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        android.graphics.drawable.Drawable art = getDrawable(icon).mutate();
        if (icon != R.drawable.tt_art_touch) art.setTint(accent);
        art.setBounds(0, 0, dp(26), dp(26));
        heading.setCompoundDrawablePadding(dp(8));
        heading.setCompoundDrawables(null, null, art, null);
    }

    LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(dp(14), dp(10), dp(14), dp(12));
        c.setBackground(shape(surface, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        body.addView(c, lp);
        return c;
    }

    LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    TextView line(LinearLayout parent, String text, int size, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(bold ? ink : muted);
        v.setPadding(0, dp(4), 0, dp(5));
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        parent.addView(v);
        return v;
    }

    Button button(LinearLayout parent, String text, boolean primary, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setTextColor(primary ? (KeyboardOptions.isDark(this) ? 0xff281746 : 0xffffffff) : accent);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x306e48b6), shape(primary ? accent : tint, 10), null));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = parent.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(2), dp(4), dp(2), dp(2));
        parent.addView(b, lp);
        return b;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    static String targets(String phrase) {
        StringBuilder keys = new StringBuilder();
        for (char c : phrase.toCharArray()) {
            if (c >= 'a' && c <= 'z') keys.append(c);
            else if (c >= '가' && c <= '힣') {
                int index = c - '가';
                keys.append(CHO.charAt(index / 588)).append(JUNG[index / 28 % 21]).append(JONG[index % 28]);
            }
        }
        return keys.toString();
    }

    int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }
}
