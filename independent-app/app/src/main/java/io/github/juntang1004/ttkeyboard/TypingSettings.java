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
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static io.github.juntang1004.ttkeyboard.CorrectionSettingsActivity.Screen;

/** Settings sections for suggestions, correction rules and touch calibration. */
final class TypingSettings {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity activity;
    private final int surface, ink, muted, accent, border;
    private Screen screen;
    private LinearLayout ruleList, excludedList;
    private EditText search;
    private TextView ruleCount, monthRate, learnedDetail, ruleDetail, spellingDetail;
    private Button addRule, excludedButton, categoryButton, sortButton, enableAll;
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
    }

    void addTo(LinearLayout page) {
        LinearLayout entries = group(page, R.string.tt_typing_title);
        entry(entries, R.id.tt_correction_entry, R.drawable.ic_suggestion, R.string.tt_correct_title,
                activity.getString(R.string.tt_correct_entry_body), () -> open(Screen.OVERVIEW));
        divider(entries);
        entry(entries, R.id.tt_touch_calibrate_button, R.drawable.tt_art_touch, R.string.tt_touch_entry_title,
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
        int hint = screen == Screen.LEARNED ? R.string.tt_learned_hint
                : screen == Screen.RULES ? R.string.tt_typing_rules_hint : R.string.tt_spell_hint;
        page.addView(note(activity.getString(hint)), params(5, 0, 0, 10));
        if (screen == Screen.RULES) {
            LinearLayout options = card(page);
            option(options, R.id.tt_personal_switch, R.string.tt_personal_toggle,
                    R.string.tt_personal_toggle_body, R.drawable.ic_robot, TypingOptions.personalRulesEnabled(activity),
                    (b, on) -> TypingOptions.setPersonalRulesEnabled(activity, on));
        }
        LinearLayout filters = card(page);
        search = field(R.id.tt_correct_search, R.string.tt_search_hint, null);
        filters.addView(search, params(3, 0, 0, 2));
        if (screen == Screen.RULES || screen == Screen.SPELLING) {
            if (screen == Screen.SPELLING) addSpellingFilters(filters);
            sortButton = action(filters, R.id.tt_correct_sort, R.string.tt_typing_rules_title, this::chooseSort);
            monthRate = note("");
            filters.addView(monthRate, params(4, 0, 0, 8));
        }
        if (screen == Screen.RULES) {
            addRule = action(filters, R.id.tt_rule_add_button, R.string.tt_typing_add, () -> showRuleDialog(null));
        }
        ruleCount = text("", 14, muted, true);
        ruleCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(ruleCount, params(16, 2, 0, 0));
        ruleList = card(page);
        ruleList.setId(screen == Screen.RULES ? R.id.tt_rule_list : R.id.tt_correct_results);
        if (screen == Screen.LEARNED) {
            LinearLayout manage = card(page);
            excludedButton = action(manage, R.id.tt_correct_excluded, R.string.tt_excluded, () -> {
                excludedOpen = !excludedOpen;
                renderExcluded();
            });
            excludedList = new LinearLayout(activity);
            excludedList.setOrientation(LinearLayout.VERTICAL);
            manage.addView(excludedList);
            divider(manage);
            action(manage, R.id.tt_clear_singles, R.string.tt_clear_singles, () -> clearLearned(true));
            action(manage, R.id.tt_clear_learned, R.string.tt_clear_learned, () -> clearLearned(false));
        } else {
            LinearLayout manage = card(page);
            if (screen == Screen.SPELLING) enableAll = action(manage, R.id.tt_correct_enable_all,
                    R.string.tt_enable_all, () -> confirm(activity.getString(R.string.tt_enable_confirm),
                    R.string.tt_spell_enable_all_action, () -> SpellBook.enableAll(activity)));
            action(manage, R.id.tt_correct_clear_hits, R.string.tt_clear_usage,
                    () -> confirm(activity.getString(R.string.tt_clear_usage_confirm), R.string.tt_typing_delete,
                            this::clearUsage));
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString().trim();
                limit = 24;
                refresh();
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

    String searchQuery() {
        return search == null ? "" : search.getText().toString();
    }

    void restoreQuery(String retained) {
        if (search != null && !retained.isEmpty()) search.setText(retained);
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
                R.string.tt_correct_retype_body, R.drawable.tt_art_learned, LearnedTypos.enabled(activity),
                (b, on) -> LearnedTypos.setEnabled(activity, on));
        LinearLayout my = group(page, R.string.tt_correct_my);
        learnedDetail = entry(my, R.id.tt_learned_entry, R.drawable.tt_art_learned, R.string.tt_learned_title,
                "", () -> open(Screen.LEARNED));
        divider(my);
        ruleDetail = entry(my, R.id.tt_rules_entry, R.drawable.tt_art_rules, R.string.tt_rules_manage_title,
                "", () -> open(Screen.RULES));
        LinearLayout spell = group(page, R.string.tt_spell_group);
        option(spell, R.id.tt_spelling_switch, R.string.tt_spell_toggle, R.string.tt_spell_toggle_body,
                R.drawable.ic_spelling, SpellBook.active(activity), (b, on) -> SpellBook.setActive(activity, on));
        divider(spell);
        spellingDetail = entry(spell, R.id.tt_spelling_entry, R.drawable.tt_art_spelling, R.string.tt_spelling_title,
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
        if (sortButton != null) sortButton.setText(activity.getString(R.string.tt_sort, sortChoices()[sort]));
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
        List<LearnedTypos.Candidate> all = LearnedTypos.list(activity, LearnedTypos.Order.COUNT);
        int found = 0;
        for (LearnedTypos.Candidate candidate : all) {
            if (!matches(candidate.from, candidate.to)) continue;
            if (++found > limit) continue;
            String pair = pair(candidate.from, candidate.to);
            entry(ruleList, View.NO_ID, R.drawable.tt_art_learned, pair,
                    activity.getString(R.string.tt_learned_times, candidate.count), () -> learnedActions(candidate));
        }
        finishList(all.size(), found, R.string.tt_learned_none);
        renderExcluded();
    }

    private void learnedActions(LearnedTypos.Candidate candidate) {
        String from = candidate.from, to = candidate.to;
        new AlertDialog.Builder(activity).setTitle(pair(from, to)).setItems(new String[]{
                activity.getString(R.string.tt_promote), activity.getString(R.string.tt_exclude),
                activity.getString(R.string.tt_typing_delete)}, (dialog, which) -> {
            if (which == 0) {
                if (!LearnedTypos.register(activity, from, to).ok())
                    Toast.makeText(activity, R.string.tt_apply_failed, Toast.LENGTH_LONG).show();
            } else if (which == 1) {
                LearnedTypos.exclude(activity, from);
            } else {
                confirm(activity.getString(R.string.tt_row_delete_confirm, pair(from, to)),
                        R.string.tt_typing_delete, () -> LearnedTypos.delete(activity, from, to));
                return;
            }
            refresh();
        }).setNegativeButton(android.R.string.cancel, null).show();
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
        ruleCount.setText(activity.getString(R.string.tt_results_count, total, found));
        if (found == 0) ruleList.addView(note(activity.getString(total == 0 ? emptyText : R.string.tt_match_none)),
                params(10, 2, 2, 10));
        if (found > limit) action(ruleList, R.id.tt_correct_more, R.string.tt_more, () -> {
            limit += 24;
            refresh();
        });
    }

    private static final class Usage {
        final int recent, total;
        final long last;
        Usage(int recent, int total, long last) {
            this.recent = recent;
            this.total = total;
            this.last = last;
        }
    }

    private static final Usage UNUSED = new Usage(0, 0, 0);

    private int compare(Usage a, Usage b, String left, String right) {
        int order = 0;
        switch (sort) {
            case 0: order = Integer.compare(b.recent, a.recent); break;
            case 1: order = Integer.compare(a.recent, b.recent); break;
            case 2: order = Integer.compare(b.total, a.total); break;
            case 3: order = Integer.compare(a.total, b.total); break;
            case 4: order = Long.compare(a.last, b.last); break;
        }
        return order != 0 ? order : sort == 6 ? right.compareTo(left) : left.compareTo(right);
    }

    private String[] sortChoices() {
        return activity.getResources().getStringArray(R.array.tt_sort_choices);
    }

    private void chooseSort() {
        new AlertDialog.Builder(activity).setTitle(R.string.tt_sort_title)
                .setSingleChoiceItems(sortChoices(), sort, (dialog, index) -> {
                    sort = index;
                    limit = 24;
                    dialog.dismiss();
                    refresh();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private String usageLine(Usage usage) {
        String date = usage.last <= 0 ? activity.getString(R.string.tt_use_never)
                : activity.getString(R.string.tt_last_date,
                android.text.format.DateFormat.getDateFormat(activity).format(new Date(usage.last)));
        return activity.getString(R.string.tt_use_line, usage.recent, usage.total, date);
    }

    private String rate(int words, double perThousand) {
        return words == 0 ? activity.getString(R.string.tt_rate_empty)
                : activity.getString(R.string.tt_rate_value, perThousand);
    }

    private void renderRules() {
        long now = System.currentTimeMillis();
        LearnedTypos.MonthRate[] months = LearnedTypos.monthComparison(activity, now);
        monthRate.setText(activity.getString(R.string.tt_month_rates, rate(months[0].words, months[0].per1000),
                rate(months[1].words, months[1].per1000)));
        Map<String, String> all = TypingOptions.rules(activity);
        Map<String, Usage> usages = new HashMap<>();
        for (LearnedTypos.RuleUsage u : LearnedTypos.ruleUsages(activity, now))
            usages.put(u.from, new Usage(u.last30, u.total, u.lastUsed));
        List<String> matching = new ArrayList<>();
        for (Map.Entry<String, String> item : all.entrySet())
            if (matches(item.getKey(), item.getValue())) matching.add(item.getKey());
        matching.sort((a, b) -> compare(usages.getOrDefault(a, UNUSED), usages.getOrDefault(b, UNUSED), a, b));
        addRule.setEnabled(all.size() < TypingOptions.MAX_RULES);
        addRule.setAlpha(addRule.isEnabled() ? 1f : 0.45f);
        for (int i = 0; i < Math.min(limit, matching.size()); i++) {
            String from = matching.get(i);
            if (i > 0) divider(ruleList);
            ruleList.addView(ruleRow(from, all.get(from), usageLine(usages.getOrDefault(from, UNUSED))));
        }
        finishList(all.size(), matching.size(), R.string.tt_typing_rules_empty);
    }

    private void addSpellingFilters(LinearLayout filters) {
        categoryButton = action(filters, R.id.tt_correct_category, R.string.tt_category_all, () -> {
            TreeSet<String> groups = new TreeSet<>();
            for (SpellBook.Item item : SpellBook.items(activity)) groups.add(item.category);
            List<String> names = new ArrayList<>();
            names.add(activity.getString(R.string.tt_category_all));
            names.addAll(groups);
            new AlertDialog.Builder(activity).setTitle(R.string.tt_category_title)
                    .setSingleChoiceItems(names.toArray(new String[0]), category.isEmpty() ? 0 : names.indexOf(category),
                            (dialog, choice) -> {
                                category = choice == 0 ? "" : names.get(choice);
                                limit = 24;
                                dialog.dismiss();
                                refresh();
                            }).setNegativeButton(android.R.string.cancel, null).show();
        });
        toggle(filters, R.id.tt_correct_off_only, R.string.tt_off_only, R.drawable.ic_controls,
                offOnly, (b, on) -> { offOnly = on; limit = 24; refresh(); });
    }

    private void renderSpelling() {
        SpellBook.Month current = SpellBook.month(activity);
        String previousMonth = java.time.YearMonth.parse(current.yearMonth).minusMonths(1).toString();
        String lastRate = activity.getString(R.string.tt_rate_empty);
        for (SpellBook.Month month : SpellBook.months(activity))
            if (month.yearMonth.equals(previousMonth)) lastRate = rate(month.words, month.perThousand);
        monthRate.setText(activity.getString(R.string.tt_month_rates, rate(current.words, current.perThousand), lastRate));
        categoryButton.setText(activity.getString(R.string.tt_category,
                category.isEmpty() ? activity.getString(R.string.tt_category_all) : category));
        List<SpellBook.Item> all = SpellBook.items(activity);
        List<SpellBook.Item> matching = new ArrayList<>();
        Map<String, Usage> usages = new HashMap<>();
        boolean hasDisabled = false;
        for (SpellBook.Item item : all) {
            boolean enabled = SpellBook.enabled(activity, item.id);
            if (!enabled) hasDisabled = true;
            if (offOnly && enabled || !category.isEmpty() && !category.equals(item.category)) continue;
            if (!item.display.contains(query) && !contains(item.wrongs, query) && !contains(item.rights, query)) continue;
            SpellBook.Stats u = SpellBook.stats(activity, item.id);
            usages.put(item.id, new Usage(u.last30, u.accepted, u.lastAcceptedMillis));
            matching.add(item);
        }
        matching.sort((a, b) -> compare(usages.get(a.id), usages.get(b.id), a.display, b.display));
        if (enableAll != null) {
            enableAll.setEnabled(hasDisabled);
            enableAll.setAlpha(hasDisabled ? 1f : .45f);
        }
        for (int i = 0; i < Math.min(limit, matching.size()); i++) {
            SpellBook.Item item = matching.get(i);
            if (i > 0) divider(ruleList);
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.VERTICAL);
            Switch enabled = new Switch(activity);
            enabled.setText(item.display);
            enabled.setTextSize(16);
            enabled.setTextColor(ink);
            enabled.setSwitchPadding(dp(12));
            enabled.setMinimumHeight(dp(48));
            enabled.setChecked(SpellBook.enabled(activity, item.id));
            enabled.setOnCheckedChangeListener((v, on) -> {
                SpellBook.setEnabled(activity, item.id, on);
                refresh();
            });
            row.addView(enabled);
            String kind = item.category;
            if (SpellBook.autoDisabled(activity, item.id)) kind += " · " + activity.getString(R.string.tt_spell_auto_off);
            row.addView(note(kind + " · " + usageLine(usages.get(item.id))), params(0, 0, 0, 6));
            if (item.wrongs.size() > 1) {
                Button forms = button(R.string.tt_more_forms, accent);
                forms.setText(activity.getString(R.string.tt_forms_count, item.wrongs.size()));
                forms.setOnClickListener(v -> showForms(item));
                row.addView(forms, new LinearLayout.LayoutParams(WRAP, WRAP));
            }
            ruleList.addView(row);
        }
        finishList(all.size(), matching.size(), R.string.tt_match_none);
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
        row.setMinimumHeight(dp(48));
        TextView pair = text(activity.getString(R.string.tt_typing_rule_item, from, to), 17, ink, true);
        pair.setContentDescription(activity.getString(R.string.tt_typing_rule_desc, from, to));
        LinearLayout label = new LinearLayout(activity);
        label.setOrientation(LinearLayout.VERTICAL);
        label.addView(pair);
        label.addView(note(usage));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
        Button edit = button(R.string.tt_typing_edit, accent);
        edit.setId(R.id.tt_rule_edit_button);
        edit.setContentDescription(activity.getString(R.string.tt_typing_edit_rule, from));
        edit.setOnClickListener(v -> showRuleDialog(from));
        row.addView(edit);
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

    /** Opens the add dialog, or the edit dialog when {@code editing} names an existing rule. */
    private void showRuleDialog(String editing) {
        String current = editing == null ? null : TypingOptions.rules(activity).get(editing);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(8), dp(24), 0);
        EditText from = field(R.id.tt_rule_from_field, R.string.tt_typing_from_hint, editing);
        EditText to = field(R.id.tt_rule_to_field, R.string.tt_typing_to_hint, current);
        form.addView(from, new LinearLayout.LayoutParams(MATCH, WRAP));
        form.addView(to, new LinearLayout.LayoutParams(MATCH, WRAP));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(editing == null ? R.string.tt_typing_dialog_add : R.string.tt_typing_dialog_edit)
                .setView(form)
                .setPositiveButton(R.string.tt_typing_save, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            TypingOptions.Result result = editing == null
                    ? TypingOptions.addRule(activity, from.getText().toString(), to.getText().toString())
                    : TypingOptions.editRule(activity, editing, from.getText().toString(), to.getText().toString());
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
        if (!art(icon)) mark.setColorFilter(accent);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark, new LinearLayout.LayoutParams(dp(30), dp(30)));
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

    private static boolean art(int icon) {
        return icon == R.drawable.tt_art_learned || icon == R.drawable.tt_art_rules
                || icon == R.drawable.tt_art_spelling || icon == R.drawable.tt_art_touch
                || icon == R.drawable.ic_spelling || icon == R.drawable.ic_controls;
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
        mark.setBounds(0, 0, dp(28), dp(28));
        if (!art(icon)) mark.setTint(accent);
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
