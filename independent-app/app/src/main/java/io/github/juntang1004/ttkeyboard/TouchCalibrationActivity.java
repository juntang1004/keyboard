package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A known target is displayed before each touch. Practice never connects to an editor. */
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

    private int prompt = -1;
    private int step;
    private String sequence;
    private LinearLayout outer, body;
    private TextView progress, example, next, instruction;
    private KeyboardPanel panel;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("터치 보정 연습");
        if (saved != null) { prompt = saved.getInt("prompt", -1); step = saved.getInt("step", 0); }
        if (prompt >= 0 && prompt < PROMPTS.length && TouchLearning.enabled(this)) practice();
        else overview();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("prompt", prompt);
        out.putInt("step", step);
    }

    @Override protected void onStart() {
        super.onStart();
        KeyFeedback.acquire(this);
    }

    @Override protected void onStop() {
        KeyFeedback.release();
        super.onStop();
    }

    private void layout() {
        int inset = dp(16);
        outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        outer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = new LinearLayout(this);
        body.setPadding(inset, dp(8), inset, dp(10));
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        setContentView(outer);
    }

    private TextView line(String text, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(3), 0, dp(4));
        body.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        parent.addView(button);
        return button;
    }

    private void overview() {
        prompt = -1;
        panel = null;
        layout();
        line("터치 보정 연습", 25, true);
        line("예문에서 표시한 키를 평소처럼 누르세요. 연습을 시작하면 터치 보정이 켜집니다. 각 키의 타점 평균과 분산만 기기에 저장합니다.", 16, false);
        line("연습 결과", 19, true);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        line((landscape ? "가로" : "세로") + " 방향에서 보정 가능한 키  ·  한국어 "
                + TouchLearning.readyKeys(this, EditorPolicy.Page.KOREAN, landscape) + "/26  ·  영어 "
                + TouchLearning.readyKeys(this, EditorPolicy.Page.ENGLISH, landscape) + "/26", 15, false);
        line("보관 중인 표본 " + TouchLearning.sampleCount(this) + "개. 같은 방향과 언어에서 한 키를 세 번 이상 연습하면 인접 경계에 적용합니다.", 15, false);
        for (EditorPolicy.Page language : new EditorPolicy.Page[]{EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH}) {
            String result = TouchLearning.strongestBias(this, language, landscape, KeyboardPanel.unshiftedLetters(language));
            if (!result.isEmpty()) line((language == EditorPolicy.Page.KOREAN ? "한국어" : "영어")
                    + " 최대 평균 치우침  ·  " + result, 14, false);
        }
        button(body, "한국어 연습 · 예문 7개", () -> start(0));
        button(body, "영어 연습 · 예문 7개", () -> start(7));
        button(body, "학습 데이터 초기화", () -> new AlertDialog.Builder(this)
                .setMessage("한국어와 영어의 모든 방향별 터치 보정값을 삭제할까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", (d, w) -> { TouchLearning.reset(this); overview(); }).show());
        button(body, "닫기", this::finish);
    }

    private void start(int first) {
        TouchLearning.setEnabled(this, true);
        prompt = first;
        step = 0;
        practice();
    }

    private void practice() {
        layout();
        progress = line("", 14, false);
        example = line("", 19, true);
        next = line("", 20, true);
        next.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        instruction = line("표시한 키를 누르세요. 띄어쓰기는 건너뜁니다.", 14, false);
        button(body, "연습 결과 보기", this::overview);
        panel = new KeyboardPanel(this, ignored -> {});
        panel.setPrivateField(false);
        outer.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        sequence = targets(PROMPTS[prompt]);
        if (step >= sequence.length()) step = 0;
        target();
    }

    private void target() {
        EditorPolicy.Page language = prompt < 7 ? EditorPolicy.Page.KOREAN : EditorPolicy.Page.ENGLISH;
        String key = sequence.substring(step, step + 1);
        progress.setText((language == EditorPolicy.Page.KOREAN ? "한국어" : "영어") + " 연습  "
                + (prompt % 7 + 1) + "/7  ·  " + (step + 1) + "/" + sequence.length());
        example.setText(PROMPTS[prompt]);
        next.setText("다음 키   " + key);
        panel.setFieldPolicy(language, false);
        panel.setPractice(key, ok -> {
            if (!TouchLearning.enabled(this)) { overview(); return; }
            if (!ok) {
                instruction.setText("표시한 키 근처를 다시 눌러 주세요.");
                return;
            }
            instruction.setText("표시한 키를 누르세요. 띄어쓰기는 건너뜁니다.");
            if (++step == sequence.length()) {
                if (++prompt == 7 || prompt == PROMPTS.length) { overview(); return; }
                step = 0;
                sequence = targets(PROMPTS[prompt]);
            }
            target();
        });
        panel.show(language, "ㅃㅉㄸㄲㅆㅒㅖ".contains(key), false, "완료", false);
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

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }
}
