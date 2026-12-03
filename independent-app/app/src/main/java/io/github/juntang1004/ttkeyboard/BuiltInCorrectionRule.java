package io.github.juntang1004.ttkeyboard;

import android.content.Context;

enum BuiltInCorrectionRule {
    BROKEN_WORD("broken_word", R.string.tt_broken_word_rule, R.string.tt_broken_word_description) {
        @Override boolean covers(String from, String to) { return BrokenWordCorrection.covers(from); }
    },
    SPACE_NEIGHBOR("space_neighbor", R.string.tt_space_neighbor_correction, R.string.tt_space_neighbor_description) {
        @Override boolean enabled(Context context) { return TypingOptions.autoCorrect(context); }
        @Override void setEnabled(Context context, boolean enabled) { TypingOptions.setAutoCorrect(context, enabled); }
        @Override boolean covers(String from, String to) { return DorokTypo.spaceRuleCovers(from, to); }
    },
    PARTICLE("particle", R.string.tt_particle_rule, R.string.tt_particle_rule_description) {
        @Override boolean covers(String from, String to) { return to.equals(SimpleKoreanCorrection.particle(from)); }
    },
    REPEATED_KEY("repeated_key", R.string.tt_repeated_key_rule, R.string.tt_repeated_key_rule_description) {
        @Override boolean covers(String from, String to) { return SimpleKoreanCorrection.coversRepeatedKey(from, to); }
    };

    private final String preference;
    final int title;
    final int description;

    BuiltInCorrectionRule(String id, int title, int description) {
        preference = "built_in_rule_" + id;
        this.title = title;
        this.description = description;
    }

    boolean enabled(Context context) {
        return TypingOptions.prefs(context).getBoolean(preference, true);
    }

    void setEnabled(Context context, boolean enabled) {
        TypingOptions.prefs(context).edit().putBoolean(preference, enabled).apply();
    }

    abstract boolean covers(String from, String to);
}
