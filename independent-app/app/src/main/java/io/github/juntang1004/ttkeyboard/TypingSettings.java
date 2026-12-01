package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.juntang1004.ttkeyboard.CorrectionSettingsActivity.Screen;
import io.github.juntang1004.ttkeyboard.CorrectionListStats.Usage;

/** Settings sections for suggestions, correction rules and touch calibration. */
final class TypingSettings {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity activity;
    private final int surface, ink, muted, accent, border, soft;
    private Screen screen;
    private LinearLayout ruleList, excludedList;
    private EditText search, inlineFrom, inlineTo;
    private TextView ruleCount, monthRate, learnedDetail, ruleDetail, spellingDetail;
    private Button addRule, excludedButton, enableAll;
    private final List<Button> sortChips = new ArrayList<>(), filterChips = new ArrayList<>();
    private String query = "", category = "";
    private boolean offOnly, excludedOpen;
    private int sort, limit = 24;

    TypingSettings(Activity activity) {
        this.activity = activity;
        boolean dark = KeyboardOptions.isDark(activity);
        boolean contrast = KeyboardOptions.highContrast(activity);
        surface = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        ink = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        muted = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff605b6c;
        accent = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        border = contrast ? Color.WHITE : dark ? 0xff565060 : 0xffd7d3df;
        soft = contrast ? Color.BLACK : dark ? 0xff342d45 : 0xffefebfa;
    }

    void addTo(LinearLayout page) {
        LinearLayout entries = group(page, R.string.tt_typing_title);
        entry(entries, R.id.tt_correction_entry, R.drawable.ic_suggestion, R.string.tt_correct_title,
                activity.getString(R.string.tt_correct_entry_body), () -> open(Screen.OVERVIEW));
        divider(entries);
        entry(entries, R.id.tt_touch_calibrate_button, R.drawable.ic_touch, R.string.tt_touch_entry_title,
                activity.getString(R.string.tt_touch_entry_body),
                () -> activity.startActivity(new Intent(activity, TouchCalibrationActivity.class)));
    }

    void addDetail(LinearLayout page, Screen screen, Bundle saved) {
        this.screen = screen;
        if (saved != null) {
            category = saved.getString("category", "");
            offOnly = saved.getBoolean("offOnly");
            excludedOpen = saved.getBoolean("excluded");
            sort = saved.getInt("sort");
            limit = saved.getInt("limit", 24);
        }
        Button back = button(R.string.tt_correct_back, accent);
        back.setId(R.id.tt_correct_back);
        back.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_previous, 0, 0, 0);
        back.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        back.setOnClickListener(v -> activity.finish());
        page.addView(back, new LinearLayout.LayoutParams(WRAP, WRAP));
        TextView title = text(activity.getString(screen.title), 27, ink, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        page.addView(title, params(6, 0, 0, 0));
        if (screen == Screen.OVERVIEW) {
            addOverview(page);
            return;
        }
        int hint = screen == Screen.LEARNED ? R.string.tt_learned_guidance
                : screen == Screen.RULES ? R.string.tt_rules_guidance : R.string.tt_spell_guidance;
        page.addView(note(activity.getString(hint)), params(4, 0, 0, 5));
        if (screen != Screen.LEARNED) addMonthCard(page);
        if (screen == Screen.RULES) addInlineRule(page);
        if (screen != Screen.RULES) {
            LinearLayout controls = card(page);
            addSearch(controls);
            if (screen == Screen.LEARNED) {
                LinearLayout actions = flow(controls, 350);
                localAction(actions, R.id.tt_clear_singles, R.string.tt_remove_singles, () -> clearLearned(true));
                localAction(actions, R.id.tt_clear_learned, R.string.tt_remove_all, () -> clearLearned(false));
            } else addSpellingFilters(controls);
        }
        ruleCount = text("", 14, muted, true);
        ruleCount.setId(R.id.tt_list_count);
        ruleCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(ruleCount, params(16, 2, 0, 0));
        if (screen != Screen.LEARNED) addSortChips(page);
        LinearLayout listCard = card(page);
        if (screen == Screen.RULES) addSearch(listCard);
        ruleList = column();
        ruleList.setId(screen == Screen.RULES ? R.id.tt_rule_list : R.id.tt_correct_results);
        listCard.addView(ruleList, params(0, 0, 0, 0));
        if (screen == Screen.LEARNED) {
            page.addView(note(activity.getString(R.string.tt_learned_footer)), params(12, 2, 2, 1));
            LinearLayout manage = card(page);
            excludedButton = action(manage, R.id.tt_correct_excluded, R.string.tt_excluded, () -> {
                excludedOpen = !excludedOpen;
                renderExcluded();
            });
            excludedList = column();
            manage.addView(excludedList);
        } else {
            int info = screen == Screen.RULES ? R.string.tt_rules_footer : R.string.tt_spell_footer;
            page.addView(note(activity.getString(info)), params(14, 2, 2, 3));
            LinearLayout manage = card(page);
            if (screen == Screen.RULES) {
                option(manage, R.id.tt_personal_switch, R.string.tt_personal_toggle,
                        R.string.tt_personal_toggle_body, R.drawable.ic_robot, TypingOptions.personalRulesEnabled(activity),
                        (b, on) -> TypingOptions.setPersonalRulesEnabled(activity, on));
                divider(manage);
            }
            action(manage, R.id.tt_correct_clear_hits, R.string.tt_clear_usage,
                    () -> confirm(activity.getString(R.string.tt_clear_usage_confirm), R.string.tt_typing_delete,
                            this::clearUsage));
        }
    }

    void addSpellFooter(LinearLayout shell) {
        LinearLayout footer = column();
        footer.setPadding(dp(16), dp(3), dp(16), dp(5));
        footer.setBackgroundColor(surface);
        divider(footer);
        enableAll = action(footer, R.id.tt_correct_enable_all, R.string.tt_enable_all,
                () -> confirm(activity.getString(R.string.tt_enable_confirm), R.string.tt_spell_enable_all_action,
                        () -> SpellBook.enableAll(activity)));
        enableAll.setGravity(Gravity.CENTER);
        shell.addView(footer);
    }

    private void addMonthCard(LinearLayout page) {
        LinearLayout summary = column();
        summary.setPadding(dp(14), dp(10), dp(14), dp(10));
        summary.setBackground(round(soft, 14, border, 1));
        summary.addView(text(activity.getString(R.string.tt_month_header), 13, muted, false));
        monthRate = text("", 16, accent, true);
        monthRate.setId(R.id.tt_month_rate);
        summary.addView(monthRate, params(2, 0, 0, 0));
        page.addView(summary, params(10, 0, 0, 0));
    }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private LinearLayout flow(LinearLayout parent, int minWidth) {
        LinearLayout line = new LinearLayout(activity);
        boolean narrow = activity.getResources().getConfiguration().screenWidthDp < minWidth
                || activity.getResources().getConfiguration().fontScale > 1.32f;
        line.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(line, params(0, 0, 0, 0));
        return line;
    }

    private void flowCell(LinearLayout line, View child, boolean weighted) {
        boolean stack = line.getOrientation() == LinearLayout.VERTICAL;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(stack ? MATCH : weighted ? 0 : WRAP, WRAP,
                !stack && weighted ? 1f : 0f);
        if (line.getChildCount() > 0 && !stack) lp.setMarginStart(dp(4));
        line.addView(child, lp);
    }

    private Button localAction(LinearLayout line, int id, int title, Runnable clicked) {
        Button button = button(title, accent);
        button.setId(id);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setMinWidth(dp(48));
        button.setOnClickListener(v -> clicked.run());
        flowCell(line, button, false);
        return button;
    }

    private void addInlineRule(LinearLayout page) {
        LinearLayout box = card(page);
        LinearLayout row = flow(box, 340);
        inlineFrom = field(R.id.tt_inline_from, R.string.tt_rule_source, null);
        inlineTo = field(R.id.tt_inline_to, R.string.tt_rule_target, null);
        flowCell(row, inlineFrom, true);
        flowCell(row, inlineTo, true);
        addRule = localAction(row, R.id.tt_rule_add_button, R.string.tt_rule_register, () -> {
            TypingOptions.Result result = TypingOptions.addRule(activity,
                    inlineFrom.getText().toString(), inlineTo.getText().toString());
            if (!result.ok()) {
                showError(result, inlineFrom, inlineTo);
                return;
            }
            inlineFrom.setText("");
            inlineTo.setText("");
            refresh();
            Toast.makeText(activity, R.string.tt_typing_saved, Toast.LENGTH_SHORT).show();
        });
        addRule.setTextColor(surface);
        addRule.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44555555),
                round(accent, 12, 0, 0), null));
    }

    private void addSearch(LinearLayout box) {
        search = field(R.id.tt_correct_search, R.string.tt_query_hint, null);
        box.addView(search, params(2, 0, 0, 2));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString().trim();
                limit = 24;
                if (ruleList != null) refresh();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    void saveFilters(Bundle state) {
        state.putString("category", category);
        state.putBoolean("offOnly", offOnly);
        state.putBoolean("excluded", excludedOpen);
        state.putInt("sort", sort);
        state.putInt("limit", limit);
    }

    static final class Draft {
        final String search, from, to;
        Draft(EditText search, EditText from, EditText to) {
            this.search = value(search); this.from = value(from); this.to = value(to);
        }
        private static String value(EditText field) { return field == null ? "" : field.getText().toString(); }
    }

    Draft retainDraft() { return new Draft(search, inlineFrom, inlineTo); }

    void restoreDraft(Object retained) {
        if (!(retained instanceof Draft)) return;
        Draft draft = (Draft) retained;
        if (search != null && !draft.search.isEmpty()) search.setText(draft.search);
        if (inlineFrom != null) {
            inlineFrom.setText(draft.from);
            inlineTo.setText(draft.to);
        }
    }

    private void addOverview(LinearLayout page) {
        LinearLayout actions = group(page, R.string.tt_correct_options);
        option(actions, R.id.tt_suggestions_switch, R.string.tt_correct_suggestion,
                R.string.tt_correct_suggestion_body, R.drawable.ic_suggestion, TypingOptions.suggestions(activity),
                (b, on) -> TypingOptions.setSuggestions(activity, on));
        divider(actions);
        option(actions, R.id.tt_autocorrect_switch, R.string.tt_correct_bottom,
                R.string.tt_correct_bottom_body, R.drawable.ic_robot, TypingOptions.autoCorrect(activity),
                (b, on) -> TypingOptions.setAutoCorrect(activity, on));
        divider(actions);
        option(actions, R.id.tt_retype_switch, R.string.tt_correct_retype,
                R.string.tt_correct_retype_body, R.drawable.ic_robot, LearnedTypos.enabled(activity),
                (b, on) -> LearnedTypos.setEnabled(activity, on));
        LinearLayout my = group(page, R.string.tt_correct_my);
        learnedDetail = entry(my, R.id.tt_learned_entry, R.drawable.ic_robot, R.string.tt_learned_title,
                "", () -> open(Screen.LEARNED));
        divider(my);
        ruleDetail = entry(my, R.id.tt_rules_entry, R.drawable.ic_switch, R.string.tt_rules_manage_title,
                "", () -> open(Screen.RULES));
        LinearLayout spell = group(page, R.string.tt_spell_group);
        option(spell, R.id.tt_spelling_switch, R.string.tt_spell_toggle, R.string.tt_spell_toggle_body,
                R.drawable.ic_spelling, SpellBook.active(activity), (b, on) -> {
                    SpellBook.setActive(activity, on);
                    spell.findViewById(R.id.tt_spelling_auto_switch).setEnabled(on);
                });
        divider(spell);
        option(spell, R.id.tt_spelling_auto_switch, R.string.tt_spelling_auto, R.string.tt_spelling_auto_body,
                R.drawable.ic_spelling, SpellBook.automatic(activity), (b, on) -> SpellBook.setAutomatic(activity, on));
        spell.findViewById(R.id.tt_spelling_auto_switch).setEnabled(SpellBook.active(activity));
        divider(spell);
        spellingDetail = entry(spell, R.id.tt_spelling_entry, R.drawable.ic_spelling, R.string.tt_spelling_title,
                "", () -> open(Screen.SPELLING));
        page.addView(note(activity.getString(R.string.tt_local_hint)), params(16, 2, 2, 0));
    }

    private void open(Screen target) {
        activity.startActivity(CorrectionSettingsActivity.intent(activity, target));
    }

    void refresh() {
        if (screen == null) return;
        if (screen == Screen.OVERVIEW) {
            learnedDetail.setText(activity.getString(R.string.tt_learned_count, LearnedTypos.count(activity)));
            ruleDetail.setText(activity.getString(R.string.tt_personal_count, TypingOptions.ruleCount(activity)));
            SpellBook.Summary summary = SpellBook.summary(activity);
            spellingDetail.setText(activity.getString(R.string.tt_spell_count, summary.total, summary.disabled));
            return;
        }
        ruleList.removeAllViews();
        updateChips();
        if (screen == Screen.LEARNED) renderLearned();
        if (screen == Screen.RULES) renderRules();
        if (screen == Screen.SPELLING) renderSpelling();
    }

    private void confirm(String message, int label, Runnable accepted) {
        new AlertDialog.Builder(activity).setMessage(message).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(label, (d, w) -> { accepted.run(); refresh(); }).show();
    }

    private void clearUsage() {
        if (screen == Screen.SPELLING) SpellBook.clearStats(activity);
        else {
            LearnedTypos.resetStats(activity);
            LearnedTypos.resetUsage(activity);
        }
    }

    private boolean matches(String from, String to) {
        return from.contains(query) || to.contains(query);
    }

    private void renderLearned() {
        List<LearnedTypos.Candidate> all = new ArrayList<>(LearnedTypos.list(activity, LearnedTypos.Order.COUNT));
        // SettingsUi.fillLearned orders equal counts by the original (typo, replacement) pair.
        all.sort((a, b) -> {
            int byCount = Integer.compare(b.count, a.count);
            if (byCount != 0) return byCount;
            int bySource = a.from.compareTo(b.from);
            return bySource != 0 ? bySource : a.to.compareTo(b.to);
        });
        int found = 0;
        for (LearnedTypos.Candidate candidate : all) {
            if (!matches(candidate.from, candidate.to)) continue;
            if (++found > limit) continue;
            if (found > 1) divider(ruleList);
            LinearLayout row = column();
            row.setPadding(0, dp(7), 0, dp(2));
            LinearLayout heading = flow(row, 300);
            String description = pair(candidate.from, candidate.to);
            flowCell(heading, text(description, 17, ink, true), true);
            flowCell(heading, note(activity.getString(R.string.tt_learn_times_new, candidate.count)), false);
            LinearLayout actions = flow(row, 350);
            actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            Button del = localAction(actions, R.id.tt_learn_delete, R.string.tt_typing_delete, () ->
                    confirm(activity.getString(R.string.tt_row_delete_confirm, description),
                    R.string.tt_typing_delete, () -> LearnedTypos.delete(activity, candidate.from, candidate.to)));
            Button ignore = localAction(actions, R.id.tt_learn_ignore, R.string.tt_learn_ignore_text, () -> {
                LearnedTypos.exclude(activity, candidate.from);
                refresh();
            });
            Button promote = localAction(actions, R.id.tt_learn_register, R.string.tt_learn_promote, () -> {
                if (!LearnedTypos.register(activity, candidate.from, candidate.to).ok())
                    Toast.makeText(activity, R.string.tt_apply_failed, Toast.LENGTH_LONG).show();
                refresh();
            });
            for (Button choice : new Button[]{del, ignore, promote}) choice.setContentDescription(
                    activity.getString(R.string.tt_learn_action_desc, description, choice.getText()));
            del.setTextColor(muted);
            ruleList.addView(row);
        }
        finishList(all.size(), found, R.string.tt_learned_none);
        renderExcluded();
    }

    private void renderExcluded() {
        List<String> ignored = LearnedTypos.excluded(activity);
        excludedButton.setText(activity.getString(R.string.tt_excluded_count, ignored.size()));
        excludedList.removeAllViews();
        if (!excludedOpen) return;
        if (ignored.isEmpty()) excludedList.addView(note(activity.getString(R.string.tt_excluded_empty)));
        for (String source : ignored) entry(excludedList, View.NO_ID, R.drawable.ic_previous, source,
                activity.getString(R.string.tt_include), () -> {
                    LearnedTypos.include(activity, source);
                    refresh();
                });
    }

    private void clearLearned(boolean singles) {
        confirm(activity.getString(singles ? R.string.tt_clear_singles_confirm : R.string.tt_clear_learned_confirm),
                R.string.tt_typing_delete, () -> {
                    if (!singles) LearnedTypos.clear(activity);
                    else {
                        List<LearnedTypos.Candidate> items = new ArrayList<>();
                        for (LearnedTypos.Candidate c : LearnedTypos.list(activity, LearnedTypos.Order.COUNT))
                            if (c.count == 1) items.add(c);
                        LearnedTypos.deleteCandidates(activity, items);
                    }
                });
    }

    private void finishList(int total, int found, int emptyText) {
        ruleCount.setText(total == found ? activity.getString(R.string.tt_list_total, total)
                : activity.getString(R.string.tt_list_search_count, total, found));
        if (found == 0) ruleList.addView(note(activity.getString(total == 0 ? emptyText : R.string.tt_match_none)),
                params(10, 2, 2, 10));
        if (found > limit) action(ruleList, R.id.tt_correct_more, R.string.tt_more, () -> {
            limit += 24;
            refresh();
        });
    }

    private static final Usage UNUSED = new Usage(0, 0, 0);

    private LinearLayout chipStrip(LinearLayout parent) {
        android.widget.HorizontalScrollView scroller = new android.widget.HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(activity);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        scroller.addView(strip);
        parent.addView(scroller, params(2, 0, 0, 2));
        return strip;
    }

    private Button chip(LinearLayout strip, int id, CharSequence label, Runnable click) {
        Button chip = button(android.R.string.ok, muted);
        chip.setId(id);
        chip.setText(label);
        chip.setTextSize(13);
        chip.setMinWidth(0);
        chip.setMinimumWidth(dp(48));
        chip.setPadding(dp(9), 0, dp(9), 0);
        chip.setOnClickListener(v -> { click.run(); limit = 24; refresh(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        if (strip.getChildCount() > 0) lp.setMarginStart(dp(4));
        strip.addView(chip, lp);
        return chip;
    }

    private static final int[] SORT_BASE = {0, 2, 4, 5};
    private static final int[] SORT_LABEL = {R.string.tt_by_recent, R.string.tt_by_total,
            R.string.tt_by_unused, R.string.tt_by_alpha};

    private void addSortChips(LinearLayout page) {
        LinearLayout strip = chipStrip(page);
        strip.setId(R.id.tt_correct_sort);
        int[] ids = {R.id.tt_sort_recent, R.id.tt_sort_total, R.id.tt_sort_unused, R.id.tt_sort_alpha};
        for (int i = 0; i < ids.length; i++) {
            final int base = SORT_BASE[i];
            sortChips.add(chip(strip, ids[i], activity.getText(SORT_LABEL[i]),
                    () -> sort = base == 4 ? 4 : sort == base ? base + 1 : base));
        }
    }

    private void updateChips() {
        for (int i = 0; i < sortChips.size(); i++) {
            int base = SORT_BASE[i];
            boolean active = sort == base || base != 4 && sort == base + 1;
            String label = activity.getString(SORT_LABEL[i]);
            if (active && base != 4) {
                boolean ascending = base == 5 ? sort == 5 : sort != base;
                label += ascending ? " ↑" : " ↓";
            }
            Button choice = sortChips.get(i);
            choice.setText(label);
            choice.setContentDescription(activity.getResources().getStringArray(R.array.tt_sort_choices)
                    [active ? sort : base]);
            setChipState(choice, active);
        }
        for (Button choice : filterChips) {
            String value = (String) choice.getTag();
            setChipState(choice, offOnly ? choice.getId() == R.id.tt_correct_off_only : category.equals(value));
        }
    }

    private void setChipState(Button choice, boolean active) {
        choice.setSelected(active);
        choice.setTextColor(active ? surface : ink);
        android.graphics.drawable.InsetDrawable background = new android.graphics.drawable.InsetDrawable(
                round(active ? accent : surface, 15, active ? accent : border, 1), 0, dp(7), 0, dp(7));
        choice.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40776bb3), background, null));
        choice.setPadding(dp(9), 0, dp(9), 0);
    }

    private static int today() { return CorrectionListStats.day(System.currentTimeMillis()); }

    private void renderRules() {
        long now = System.currentTimeMillis();
        LearnedTypos.MonthRate[] months = LearnedTypos.monthComparison(activity, now);
        monthRate.setText(CorrectionListStats.rateLine("자동 교정", months[0].corrections, months[0].words,
                months[1].corrections, months[1].words));
        int day = CorrectionListStats.day(now);
        Map<String, String> all = TypingOptions.rules(activity);
        Map<String, Usage> usages = new HashMap<>();
        for (LearnedTypos.RuleUsage u : LearnedTypos.ruleUsages(activity, now))
            usages.put(u.from, new Usage(u.last30, u.total, u.lastUsed));
        List<String> matching = new ArrayList<>();
        for (Map.Entry<String, String> item : all.entrySet())
            if (matches(item.getKey(), item.getValue())) matching.add(item.getKey());
        matching.sort((a, b) -> CorrectionListStats.sortCmp(sort, day,
                usages.getOrDefault(a, UNUSED), usages.getOrDefault(b, UNUSED), a, b));
        for (int i = 0; i < Math.min(limit, matching.size()); i++) {
            String from = matching.get(i);
            if (i > 0) divider(ruleList);
            ruleList.addView(ruleRow(from, all.get(from), usages.getOrDefault(from, UNUSED).line(day)));
        }
        finishList(all.size(), matching.size(), R.string.tt_typing_rules_empty);
    }

    private void addSpellingFilters(LinearLayout controls) {
        LinearLayout strip = chipStrip(controls);
        strip.setId(R.id.tt_correct_category);
        addFilter(strip, R.id.tt_filter_all, activity.getString(R.string.tt_all_filter), "", false);
        addFilter(strip, R.id.tt_correct_off_only, activity.getString(R.string.tt_off_filter), null, true);
        java.util.LinkedHashSet<String> groups = new java.util.LinkedHashSet<>();
        for (SpellBook.Item item : SpellBook.items(activity)) groups.add(item.category);
        for (String group : groups)
            addFilter(strip, "ㅔ·ㅐ".equals(group) ? R.id.tt_filter_vowels : View.NO_ID, group, group, false);
    }

    private void addFilter(LinearLayout strip, int id, String label, String value, boolean off) {
        Button choice = chip(strip, id, label, () -> {
            offOnly = off;
            category = off ? "" : value;
        });
        choice.setTag(value);
        filterChips.add(choice);
    }

    private void renderSpelling() {
        SpellBook.Month current = SpellBook.month(activity);
        String previousMonth = java.time.YearMonth.parse(current.yearMonth).minusMonths(1).toString();
        int oldCount = 0, oldWords = 0;
        for (SpellBook.Month month : SpellBook.months(activity))
            if (month.yearMonth.equals(previousMonth)) { oldCount = month.accepted; oldWords = month.words; break; }
        monthRate.setText(CorrectionListStats.rateLine("맞춤법 제안 수락", current.accepted, current.words,
                oldCount, oldWords));
        int day = today();
        List<SpellBook.Item> all = SpellBook.items(activity);
        List<SpellBook.Item> matching = new ArrayList<>();
        Map<String, Usage> usages = new HashMap<>();
        int disabled = 0;
        for (SpellBook.Item item : all) {
            boolean enabled = SpellBook.enabled(activity, item.id);
            if (!enabled) disabled++;
            if (offOnly && enabled || !category.isEmpty() && !category.equals(item.category)) continue;
            if (!item.display.contains(query) && !contains(item.wrongs, query) && !contains(item.rights, query)) continue;
            SpellBook.Stats u = SpellBook.stats(activity, item.id);
            usages.put(item.id, new Usage(u.last30, u.accepted, u.lastAcceptedMillis));
            matching.add(item);
        }
        matching.sort((a, b) -> CorrectionListStats.sortCmp(sort, day, usages.get(a.id), usages.get(b.id),
                a.display, b.display));
        if (enableAll != null) {
            enableAll.setText(disabled > 0 ? activity.getString(R.string.tt_spell_enable_number, disabled)
                    : activity.getString(R.string.tt_spell_no_off));
            enableAll.setEnabled(disabled > 0);
            enableAll.setAlpha(disabled > 0 ? 1f : .65f);
        }
        for (int i = 0; i < Math.min(limit, matching.size()); i++) {
            SpellBook.Item item = matching.get(i);
            if (i > 0) divider(ruleList);
            spellRow(item, usages.get(item.id).line(day));
        }
        finishList(all.size(), matching.size(), R.string.tt_match_none);
    }

    private void spellRow(SpellBook.Item item, String usage) {
        boolean enabled = SpellBook.enabled(activity, item.id);
        LinearLayout row = flow(ruleList, 300);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout label = column();
        TextView title = text(item.display, 17, ink, true);
        label.addView(title);
        String status = activity.getString(enabled ? R.string.tt_spell_is_on :
                SpellBook.autoDisabled(activity, item.id) ? R.string.tt_spell_auto_off : R.string.tt_spell_is_off);
        String forms = activity.getString(R.string.tt_spell_forms_label, item.wrongs.size());
        label.addView(note(status + " · " + item.category + " · " + forms));
        label.addView(note(usage));
        if (item.wrongs.size() > 1) {
            label.setId(R.id.tt_spell_forms);
            label.setFocusable(true);
            label.setMinimumHeight(dp(48));
            label.setContentDescription(activity.getString(R.string.tt_forms_desc, item.display)
                    + ", " + status + ", " + forms + ", " + usage);
            label.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40776bb3), null, round(Color.WHITE, 7, 0, 0)));
            label.setOnClickListener(v -> showForms(item));
        }
        flowCell(row, label, true);
        int actionLabel = enabled ? R.string.tt_spell_off_action : R.string.tt_spell_on_action;
        Button action = localAction(row, R.id.tt_spell_toggle_row, actionLabel, () -> {
            SpellBook.setEnabled(activity, item.id, !enabled);
            refresh();
        });
        action.setContentDescription(activity.getString(R.string.tt_spell_toggle_item, item.display, action.getText()));
    }

    private static boolean contains(List<String> values, String part) {
        for (String value : values) if (value.contains(part)) return true;
        return false;
    }

    private void showForms(SpellBook.Item item) {
        StringBuilder message = new StringBuilder();
        for (int i = 0; i < item.wrongs.size(); i++) {
            if (i > 0) message.append('\n');
            message.append(pair(item.wrongs.get(i), item.rights.get(i)));
        }
        new AlertDialog.Builder(activity).setTitle(item.display).setMessage(message.toString())
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private String pair(String from, String to) {
        return activity.getString(R.string.tt_typing_rule_item, from, to);
    }

    private View ruleRow(String from, String to, String usage) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView pair = text(pair(from, to), 17, ink, true);
        LinearLayout label = column();
        label.setId(R.id.tt_rule_edit_button);
        label.setPadding(0, dp(6), dp(4), dp(6));
        label.setMinimumHeight(dp(48));
        label.setFocusable(true);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40776bb3), null, round(Color.WHITE, 7, 0, 0)));
        label.addView(pair);
        label.addView(note(usage));
        label.setContentDescription(pair(from, to) + ", " + usage + ", " + activity.getString(R.string.tt_typing_edit));
        label.setOnClickListener(v -> showRuleDialog(from));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
        Button delete = button(R.string.tt_typing_delete, muted);
        delete.setId(R.id.tt_rule_delete_button);
        delete.setContentDescription(activity.getString(R.string.tt_typing_delete_rule, from));
        delete.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.tt_typing_delete_confirm,
                        activity.getString(R.string.tt_typing_rule_item, from, to)))
                .setPositiveButton(R.string.tt_typing_delete, (d, w) -> {
                    TypingOptions.Result result = TypingOptions.removeRule(activity, from);
                    refresh();
                    if (result.ok()) Toast.makeText(activity, R.string.tt_typing_deleted, Toast.LENGTH_SHORT).show();
                    else if (result == TypingOptions.Result.SAVE_FAILED)
                        Toast.makeText(activity, R.string.tt_correct_save_failed, Toast.LENGTH_LONG).show();
                }).setNegativeButton(android.R.string.cancel, null).show());
        row.addView(delete);
        return row;
    }

    /** Existing rules open in an editor while the inline form stays available for new entries. */
    private void showRuleDialog(String editing) {
        String current = TypingOptions.rules(activity).get(editing);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(8), dp(24), 0);
        EditText from = field(R.id.tt_rule_from_field, R.string.tt_typing_from_hint, editing);
        EditText to = field(R.id.tt_rule_to_field, R.string.tt_typing_to_hint, current);
        form.addView(from, new LinearLayout.LayoutParams(MATCH, WRAP));
        form.addView(to, new LinearLayout.LayoutParams(MATCH, WRAP));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.tt_typing_dialog_edit)
                .setView(form)
                .setPositiveButton(R.string.tt_typing_save, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            TypingOptions.Result result = TypingOptions.editRule(activity, editing,
                    from.getText().toString(), to.getText().toString());
            if (result.ok()) {
                dialog.dismiss();
                refresh();
                Toast.makeText(activity, R.string.tt_typing_saved, Toast.LENGTH_SHORT).show();
            } else {
                showError(result, from, to);
            }
        });
    }

    private void showError(TypingOptions.Result result, EditText from, EditText to) {
        EditText target = result == TypingOptions.Result.EMPTY && from.getText().toString().trim().length() > 0
                ? to : from;
        String message;
        switch (result) {
            case EMPTY: message = activity.getString(R.string.tt_typing_err_empty); break;
            case SAME: message = activity.getString(R.string.tt_typing_err_same); break;
            case TOO_LONG: message = activity.getString(R.string.tt_typing_err_long, TypingOptions.MAX_LENGTH); break;
            case SPACE: message = activity.getString(R.string.tt_typing_err_space); break;
            case JAMO_ONLY: message = activity.getString(R.string.tt_typing_err_jamo); break;
            case CONTROL: message = activity.getString(R.string.tt_typing_err_control); break;
            case TOO_MANY: message = activity.getString(R.string.tt_typing_err_many, TypingOptions.MAX_RULES); break;
            case SAVE_FAILED: message = activity.getString(R.string.tt_correct_save_failed); break;
            default: message = activity.getString(R.string.tt_typing_err_missing); break;
        }
        target.setError(message);
        target.requestFocus();
    }

    private EditText field(int id, int hint, String value) {
        EditText field = new EditText(activity);
        field.setId(id);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(TypingOptions.MAX_LENGTH * 2)});
        field.setTextSize(18);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setMinimumHeight(dp(48));
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (value != null) {
            field.setText(value);
            field.setSelection(value.length());
        }
        return field;
    }

    private LinearLayout group(LinearLayout page, int title) {
        TextView heading = text(activity.getString(title), 18, ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        page.addView(heading, params(22, 0, 0, 0));
        return card(page);
    }

    private LinearLayout card(LinearLayout page) {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(round(surface, 14, border, 1));
        group.setPadding(dp(14), dp(5), dp(14), dp(5));
        page.addView(group, params(8, 0, 0, 0));
        return group;
    }

    private Button action(LinearLayout group, int id, int label, Runnable clicked) {
        Button button = button(label, accent);
        button.setId(id);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setOnClickListener(v -> clicked.run());
        group.addView(button, params(0, 0, 0, 0));
        return button;
    }

    private void option(LinearLayout group, int id, int label, int description, int icon,
                        boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        Switch control = toggle(group, id, label, icon, checked, listener);
        String title = activity.getString(label);
        String hint = activity.getString(description);
        android.text.SpannableString words = new android.text.SpannableString(title + "\n" + hint);
        words.setSpan(new android.text.style.RelativeSizeSpan(.80f), title.length() + 1, words.length(), 0);
        words.setSpan(new android.text.style.ForegroundColorSpan(muted), title.length() + 1, words.length(), 0);
        control.setText(words);
        control.setPadding(0, dp(10), 0, dp(10));
    }

    private TextView entry(LinearLayout group, int id, int icon, int label, String detail, Runnable clicked) {
        return entry(group, id, icon, activity.getString(label), detail, clicked);
    }

    private TextView entry(LinearLayout group, int id, int icon, String label, String detail, Runnable clicked) {
        LinearLayout row = new LinearLayout(activity);
        row.setId(id);
        row.setMinimumHeight(dp(66));
        row.setPadding(0, dp(7), 0, dp(7));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setOnClickListener(v -> clicked.run());
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40776bb3), null, round(Color.WHITE, 8, 0, 0)));
        ImageView mark = new ImageView(activity);
        mark.setImageResource(icon);
        mark.setImageTintList(ColorStateList.valueOf(accent));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout textBlock = new LinearLayout(activity);
        textBlock.setOrientation(LinearLayout.VERTICAL);
        textBlock.setPadding(dp(12), 0, dp(4), 0);
        TextView title = text(label, 16, ink, true);
        textBlock.addView(title);
        TextView description = note(detail);
        textBlock.addView(description, params(2, 0, 0, 0));
        row.addView(textBlock, new LinearLayout.LayoutParams(0, WRAP, 1));
        ImageView next = new ImageView(activity);
        next.setImageResource(R.drawable.ic_next);
        next.setColorFilter(muted);
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(next, new LinearLayout.LayoutParams(dp(18), dp(18)));
        group.addView(row, params(0, 0, 0, 0));
        return description;
    }

    private Switch toggle(LinearLayout group, int id, int label, int icon, boolean checked,
                          CompoundButton.OnCheckedChangeListener listener) {
        Switch toggle = new Switch(activity);
        toggle.setId(id);
        toggle.setText(label);
        toggle.setTextSize(16);
        toggle.setTextColor(ink);
        toggle.setMinimumHeight(dp(56));
        toggle.setCompoundDrawablePadding(dp(12));
        android.graphics.drawable.Drawable mark = activity.getDrawable(icon).mutate();
        mark.setBounds(0, 0, dp(24), dp(24));
        mark.setTint(accent);
        toggle.setCompoundDrawablesRelative(mark, null, null, null);
        toggle.setSwitchPadding(dp(8));
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        group.addView(toggle, params(0, 0, 0, 0));
        return toggle;
    }

    private Button button(int label, int color) {
        Button button = new Button(activity);
        button.setText(label);
        button.setTextSize(14);
        button.setTextColor(color);
        button.setAllCaps(false);
        button.setLetterSpacing(0f);
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setPadding(dp(12), dp(4), dp(12), dp(4));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x556e60a0),
                round(Color.TRANSPARENT, 9, 0, 0), round(Color.WHITE, 9, 0, 0)));
        return button;
    }

    private TextView note(String message) {
        return text(message, 13, muted, false);
    }

    private TextView text(String message, int sp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(message);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private void divider(LinearLayout parent) {
        View line = new View(activity);
        line.setBackgroundColor(border);
        parent.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));
    }

    private GradientDrawable round(int fill, int radius, int outline, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        if (width > 0) d.setStroke(dp(width), outline);
        return d;
    }

    private LinearLayout.LayoutParams params(int top, int start, int end, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(top);
        p.bottomMargin = dp(bottom);
        p.setMarginStart(dp(start));
        p.setMarginEnd(dp(end));
        return p;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
