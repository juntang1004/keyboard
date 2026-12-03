package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.os.SystemClock;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** An in-memory window of keys typed in the current ordinary text field. */
final class CorrectionSession {
    private static final int MAX_KEYS = 64;
    private static final long DOUBLE_SPACE_MILLIS = 1200;
    private final StringBuilder keys = new StringBuilder();
    private final float[] directionalTouches = new float[MAX_KEYS];
    private final boolean[] shiftedTrace = new boolean[MAX_KEYS];
    private final Map<Integer, String> neighbors = new HashMap<>();
    private final FixLearn learning = new FixLearn();
    private FixLearn.Result pendingRetype;
    private Context context;
    private int awaitedDeleteCaret = -1;
    private boolean edited;
    private int learningStart = -1;
    private SpellBook.Match spelling, undoSpelling;
    private List<String> matchedRules = Collections.emptyList();
    private Map<String, String> rules = Collections.emptyMap();
    private Map<String, String> automaticRules = Collections.emptyMap();
    private Set<String> excludedRecommendations = Collections.emptySet();
    private boolean suggestions, automatic, overflow;
    private boolean catalogOnly;
    private boolean brokenWordEnabled, brokenWordCandidate, brokenTraceValid;
    private boolean landscape, splitKeyboard;
    private int start = -1;
    private final DorokTypo dorok = new DorokTypo();
    private final android.os.Handler previewHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingPreview;
    private String pendingLabel;
    private boolean combined, pendingCombined;
    private boolean holdCorrectionSlot;
    private boolean pendingBoundary;
    private Runnable onPreview;
    private String appliedLabel;
    private final Runnable clearApplied = () -> {
        appliedLabel = null;
        if (onPreview != null) onPreview.run();
    };

    String appliedLabel() { return appliedLabel; }
    String pendingLabel() { return pendingLabel; }
    boolean holdsCorrectionSlot() { return holdCorrectionSlot; }
    boolean combinedPreview() { return label() != null ? combined : pendingCombined; }

    private void showApplied(String label) {
        previewHandler.removeCallbacks(clearApplied);
        appliedLabel = label;
        previewHandler.postDelayed(clearApplied, 300);
    }

    private void hideApplied() {
        previewHandler.removeCallbacks(clearApplied);
        appliedLabel = null;
    }

    void setOnPreview(Runnable listener) { onPreview = listener; }

    private void cancelPreview() {
        pendingLabel = null;
        pendingCombined = false;
        pendingBoundary = false;
        if (pendingPreview != null) {
            previewHandler.removeCallbacks(pendingPreview);
            pendingPreview = null;
        }
    }

    /** DOROK Typo.schedule waits until composition has reached the remote editor. */
    private void scheduleDorok(EditorAdapter adapter, InputConnection ic, String previousLabel, boolean previousCombined) {
        if (spelling != null || brokenWordCandidate || dorok.log.size() < 3 || (!dorok.hasAlternatives()
                && keys.indexOf("ㅜ") < 0 && keys.indexOf("ㅠ") < 0)) return;
        // Preserve the toolbar slot for this word while the remote editor catches up.
        // This label is only for display; label() still returns the current verified candidate.
        pendingLabel = previousLabel;
        pendingCombined = previousLabel != null && previousCombined;
        if (previousLabel != null) holdCorrectionSlot = true;
        pendingPreview = () -> {
            pendingPreview = null;
            pendingLabel = null;
            pendingCombined = false;
            if (adapter.page() == EditorPolicy.Page.KOREAN && !adapter.hasSelection()
                    && adapter.caretPosition() >= 0 && ic != null) {
                String typed = edited ? ownedEditedWord(adapter, ic) : TypoEngine.compose(keys.toString());
                String before = verifiedTail(adapter, ic, 256);
                if (before != null && before.endsWith(typed) && start >= 0 && start + typed.length() == adapter.caretPosition())
                    evaluateKorean(dorok.log, before, typed, adapter.caretPosition());
            }
            if (onPreview != null) onPreview.run();
        };
        previewHandler.postDelayed(pendingPreview, 110);
    }
    private String original, replacement, chipText;
    private int candidateStart = -1;
    private DorokTypo.Stroke suggestedStroke;
    private boolean autoEligible;
    private String trailing = "";
    private String completedSuffix;
    private int completedEnd = -1;
    private String undoOriginal, undoReplacement;
    private long undoTime;
    private long spaceTime = -1;
    private int undoEnd = -1;
    private String confirmedNeighbor;

    void configure(Context context, boolean suggestions, boolean automatic, Map<String, String> personalRules,
                   boolean catalogOnly) {
        this.context = context.getApplicationContext();
        this.suggestions = suggestions;
        this.automatic = automatic;
        this.catalogOnly = catalogOnly;
        if (catalogOnly) {
            clear();
            return;
        }
        brokenWordEnabled = BuiltInCorrectionRule.BROKEN_WORD.enabled(context);
        excludedRecommendations = TypingOptions.excludedRecommendations(context);
        automaticRules = RecommendedCorrections.activePatterns(excludedRecommendations);
        rules = new HashMap<>(automaticRules);
        boolean personalAuto = TypingOptions.personalRulesEnabled(context);
        for (Map.Entry<String, String> entry : personalRules.entrySet()) {
            String from = entry.getKey(), to = entry.getValue();
            if (RecommendedCorrections.excludedPair(excludedRecommendations, from, to)) continue;
            if (personalAuto) {
                automaticRules.put(from, to);
                rules.put(from, to);
            } else rules.putIfAbsent(from, to);
        }
        clear();
    }

    String label() {
        if (spelling == null) return suggestions ? (chipText == null ? replacement : chipText) : null;
        if (!SpellBook.active(context)) return null;
        for (String id : spelling.ruleIds) if (!SpellBook.enabled(context, id)) return null;
        return replacement;
    }

    boolean expectsDeleteSelection(int start, int end) {
        boolean expected = awaitedDeleteCaret >= 0 && start == awaitedDeleteCaret && start == end;
        awaitedDeleteCaret = -1;
        return expected;
    }

    String takeConfirmedNeighbor() {
        String result = confirmedNeighbor;
        confirmedNeighbor = null;
        return result;
    }

    void clear() {
        discardRetype();
        hideApplied();
        completedSuffix = null;
        completedEnd = -1;
        dorok.log.clear();
        resetTrace();
        undoOriginal = undoReplacement = confirmedNeighbor = null;
        undoSpelling = null;
        spaceTime = -1;
    }

    private void resetTrace() {
        resetTrace(false);
    }

    private void resetTrace(boolean keepLearning) {
        cancelPreview();
        holdCorrectionSlot = false;
        keys.setLength(0);
        neighbors.clear();
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        autoEligible = false;
        combined = false;
        brokenWordCandidate = false;
        brokenTraceValid = true;
        start = -1;
        trailing = "";
        overflow = false;
        edited = false;
        spelling = null;
        awaitedDeleteCaret = -1;
        matchedRules = Collections.emptyList();
        if (!keepLearning) {
            learning.reset();
            learningStart = -1;
        }
    }

    boolean dispatch(String key, String alternative, float x, float y, float directionalX, boolean landscape,
                     boolean splitKeyboard,
                     EditorAdapter adapter, InputConnection connection) {
        boolean space = "@space".equals(key);
        long now = SystemClock.uptimeMillis();
        boolean repeatSpace = space && spaceTime >= 0 && now - spaceTime <= DOUBLE_SPACE_MILLIS;
        spaceTime = -1;
        // Finish a deferred correction before composing the next word or handling the second space.
        if (pendingBoundary && (repeatSpace || key != null && key.length() == 1 && Character.isLetter(key.charAt(0)))) {
            previewHandler.removeCallbacks(pendingPreview);
            pendingPreview.run();
        }
        String previousLabel = pendingLabel != null ? pendingLabel : chipText != null ? label() : null;
        boolean previousCombined = combinedPreview();
        cancelPreview();
        hideApplied();
        completedSuffix = null;
        completedEnd = -1;
        if (key == null || key.isEmpty()) return false;
        if (!EditorPolicy.isTextPage(adapter.page())) {
            clear();
            return adapter.onKey(key);
        }
        if ("@dismiss".equals(key)) { clear(); return false; }
        if ("@accept".equals(key)) {
            if (label() != null) apply(adapter, connection, true);
            return false;
        }
        if (repeatSpace && undo(adapter, connection)) return false;
        if ("@backspace".equals(key)) {
            holdCorrectionSlot = false;
            discardRetype();
            if (undo(adapter, connection)) return false;
            undoOriginal = undoReplacement = null;
            undoSpelling = null;
            return delete(adapter, connection);
        }
        undoOriginal = undoReplacement = null;
        undoSpelling = null;
        if ("@shift".equals(key)) return adapter.onKey(key);
        boolean korean = adapter.page() == EditorPolicy.Page.KOREAN;
        String boundary = null;
        if (space) boundary = " ";
        else if ("@enter".equals(key)) boundary = adapter.entersNewline() ? "\n" : "";
        else if (key.length() == 1 && ".,!?;:…".contains(key)) boundary = key;
        if (boundary != null) {
            if (space) spaceTime = now;
            boolean redraw = boundary(key, boundary, adapter, connection);
            if (!catalogOnly && korean && space && (suggestions || automatic || TouchLearning.enabled(context)))
                dorok.push(' ', x, y, context, landscape);
            else dorok.log.clear();
            return redraw;
        }
        boolean isLetter = key.length() == 1 && Character.isLetter(key.charAt(0));
        if (!isLetter) { clear(); return adapter.onKey(key); }
        if (!trailing.isEmpty() || keys.length() == 0) {
            previousLabel = null;
            if (!trailing.isEmpty()) resetTrace(learning.awaitingRetype());
        }
        if (keys.length() == MAX_KEYS) {
            resetTrace();
            overflow = true;
        }
        if (!overflow) {
            if (keys.length() == 0) {
                this.landscape = landscape;
                this.splitKeyboard = splitKeyboard;
                if (adapter.caretPosition() < 0 && !adapter.hasSelection())
                    recoverCaret(adapter, connection);
                start = adapter.caretPosition();
            }
            if (landscape != this.landscape || splitKeyboard != this.splitKeyboard) brokenTraceValid = false;
            if (alternative != null && !Float.isFinite(x)) neighbors.put(keys.length(), "@space".equals(alternative) ? " " : alternative);
            directionalTouches[keys.length()] = directionalX;
            shiftedTrace[keys.length()] = adapter.shifted();
            keys.append(key);
            if (!catalogOnly && korean && (suggestions || automatic || TouchLearning.enabled(context))) {
                dorok.push(key.charAt(0), x, y, context, landscape);
            }
        }
        boolean learn = !catalogOnly && korean && !overflow && LearnedTypos.enabled(context);
        if (learn) learning.beforeKey(retypedText(adapter, connection));
        boolean redraw = adapter.onKey(key);
        if (learn) {
            char ch = key.charAt(0);
            String id = FixLearn.idOf(ch);
            if (id != null) {
                int index = TouchGeometry.index(adapter.page(), key);
                float dx = Float.NaN, dy = Float.NaN;
                if (TouchGeometry.valid(index) && Float.isFinite(x) && Float.isFinite(y)) {
                    android.graphics.RectF rect = TouchGeometry.bounds(index);
                    dx = (x - rect.centerX()) / TouchGeometry.geo().uw;
                    dy = (y - rect.centerY()) / TouchGeometry.geo().uh;
                }
                recordRetype(new FixLearn.Key(id, ch, dx, dy), adapter, connection);
            } else {
                learning.reset();
                learningStart = -1;
            }
        }
        if (!overflow) {
            evaluate(adapter, connection);
            if (suggestions) scheduleDorok(adapter, connection, previousLabel, previousCombined);
        }
        return redraw;
    }

    private void evaluate(EditorAdapter adapter, InputConnection ic) {
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        spelling = null;
        matchedRules = Collections.emptyList();
        autoEligible = false;
        combined = false;
        brokenWordCandidate = false;
        if (start < 0 || keys.length() == 0 || adapter.hasSelection()) return;
        Map<Integer, String> evidence = neighbors;
        String raw = edited ? ownedEditedWord(adapter, ic) : keys.toString();
        if (edited) evidence = Collections.emptyMap();
        String typed = TypoEngine.compose(raw);
        if (start + typed.length() != adapter.caretPosition()) return;
        // Score this token as a complete word for the toolbar. Only a real boundary can auto-commit it.
        if (catalogOnly) {
            if (adapter.page() == EditorPolicy.Page.KOREAN) evaluateSpelling(typed, ic);
            return;
        }
        String scoredText = typed + " ";
        List<TypoEngine.Candidate> candidates = evidence.isEmpty() && rules.isEmpty()
                ? Collections.emptyList() : KoreanLexicon.current().analyze(raw + " ", evidence, rules);
        for (TypoEngine.Candidate c : candidates) {
            boolean auto = c.automaticEligible
                    && (c.source == TypoEngine.Source.RULE || automatic)
                    && rulesCanApplyAutomatically(c.matchedRules);
            if (!suggestions && !auto) continue;
            if (!scoredText.startsWith(c.original, c.start)) continue;
            String result = scoredText.substring(0, c.start) + c.replacement
                    + scoredText.substring(c.start + c.original.length());
            if (!result.endsWith(" ")) continue;
            original = typed;
            candidateStart = start;
            replacement = result.substring(0, result.length() - 1);
            autoEligible = auto;
            matchedRules = c.matchedRules;
            return;
        }
        if (adapter.page() == EditorPolicy.Page.KOREAN) {
            evaluateSpelling(typed, ic);
            if (replacement == null && offerSimpleKorean(raw, typed)) return;
            if (replacement == null && brokenWordEnabled && brokenTraceValid && offerBrokenWord(typed)) return;
            // A high-confidence isolated vowel split can be previewed from our own keystrokes.
            // The replacement still requires the editor to confirm the suffix at the boundary.
            if (replacement == null && (suggestions || automatic)
                    && (typed.indexOf('ㅜ') >= 0 || typed.indexOf('ㅠ') >= 0)) {
                DorokTypo.Fix split = DorokTypo.findIsolatedVowelSplit(typed);
                if (split != null) offerSplit(split, adapter.caretPosition());
            }
        }
    }

    private boolean offerBrokenWord(String typed) {
        String trace = keys.toString();
        if (edited && !TypoEngine.compose(trace).equals(typed)) return false;
        BrokenWordCorrection.Result fix = BrokenWordCorrection.find(trace, typed, directionalTouches, shiftedTrace,
                context, landscape, splitKeyboard);
        if (fix == null || (!fix.automatic() && !suggestions)) return false;
        original = typed;
        candidateStart = start;
        replacement = chipText = fix.text();
        autoEligible = fix.automatic();
        brokenWordCandidate = true;
        return true;
    }

    private boolean offerSimpleKorean(String raw, String typed) {
        String fix = null;
        if (BuiltInCorrectionRule.PARTICLE.enabled(context)) fix = SimpleKoreanCorrection.particle(typed);
        if (fix == null && !edited && brokenTraceValid && BuiltInCorrectionRule.REPEATED_KEY.enabled(context))
            fix = SimpleKoreanCorrection.repeatedKey(raw, typed);
        if (fix == null) return false;
        return offerBuiltIn(typed, fix);
    }

    private boolean offerBuiltIn(String typed, String fixed) {
        original = typed;
        candidateStart = start;
        replacement = chipText = fixed;
        autoEligible = true;
        brokenWordCandidate = true;
        return true;
    }

    private boolean rulesCanApplyAutomatically(List<String> matches) {
        for (String from : matches) {
            if (!rules.get(from).equals(automaticRules.get(from))) return false;
        }
        return true;
    }

    private void evaluateSpelling(String typed, InputConnection ic) {
        spelling = SpellBook.suggest(context, typed);
        if (spelling == null) return;
        original = typed;
        candidateStart = start;
        replacement = spelling.replacement;
        autoEligible = SpellBook.automatic(context) && spellingCanAutoApply(typed, ic);
    }

    private void evaluateSentenceEnd(String text, int end) {
        SpellBook.Match match = SpellBook.suggestSentenceEnd(context, text);
        if (match == null) return;
        spelling = match;
        original = match.original;
        replacement = match.replacement;
        candidateStart = end - original.length();
        autoEligible = SpellBook.automatic(context);
    }

    private void evaluateKorean(List<DorokTypo.Stroke> strokes, String before, String typed, int end) {
        if (spelling != null || brokenWordCandidate) return;
        DorokTypo.Fix split = null;
        if (automatic || suggestions) {
            DorokTypo.Fix multiple = DorokTypo.findMultipleIsolatedVowelSplits(before);
            if (multiple != null) {
                applyStandalonePlan(multiple, strokes, before, end, true);
                return;
            }
            split = DorokTypo.findIsolatedVowelSplit(before);
            if (split != null && (split.newTail.length() < split.oldTail.length()
                    || split.shortSplit && matchedRules.isEmpty() && spelling == null)) {
                applyStandalonePlan(split, strokes, before, end, false);
                return;
            }
        }
        if (!strokes.isEmpty()) evaluateDorok(strokes, before, end);
        if (replacement == null && split != null) offerSplit(split, end);
        if (!combined && automatic && (candidateStart >= start || replacement == null)) applyExtraVowelRules(typed);
    }

    private void offerSplit(DorokTypo.Fix split, int end) {
        original = split.oldTail;
        candidateStart = end - original.length();
        replacement = split.newTail;
        chipText = split.label;
        autoEligible = automatic;
    }

    private void applyStandalonePlan(DorokTypo.Fix plan, List<DorokTypo.Stroke> strokes,
                                     String before, int end, boolean multiple) {
        int first = before.length() - plan.oldTail.length();
        String prepared = before.substring(0, first) + plan.newTail;
        List<DorokTypo.Stroke> adjusted = DorokTypo.applyVowelEditsToStrokes(strokes, plan);
        boolean additional = !adjusted.isEmpty()
                && evaluateDorok(adjusted, prepared, end + prepared.length() - before.length())
                && (!automatic || autoEligible);
        if (additional) {
            int at = prepared.length() - original.length();
            first = Math.min(first, at);
            prepared = prepared.substring(0, at) + replacement;
        }
        CorrectionBatch.Result batch = CorrectionBatch.apply(prepared.substring(first), automaticRules);
        original = before.substring(first);
        candidateStart = end - original.length();
        replacement = chipText = batch.text;
        matchedRules = batch.hits;
        spelling = null;
        suggestedStroke = null;
        autoEligible = automatic;
        combined = multiple || additional;
    }

    private boolean evaluateDorok(List<DorokTypo.Stroke> strokes, String before, int end) {
        int windowStart = DorokTypo.windowStart(strokes);
        DorokTypo.Fix fix = dorok.findInText(strokes, before, windowStart);
        if (fix == null || (replacement != null && !matchedRules.isEmpty() && !DorokTypo.automatic(fix))) return false;
        boolean auto = automatic && DorokTypo.automatic(fix);
        if (!suggestions && !auto) return false;
        suggestedStroke = strokes.get(fix.strokeIndex);
        spelling = null;
        original = fix.oldTail;
        replacement = fix.newTail;
        chipText = fix.label;
        candidateStart = end - original.length();
        autoEligible = auto;
        // A newly inserted space must not push another candidate out of the original window.
        java.util.ArrayList<DorokTypo.Stroke> working = new java.util.ArrayList<>(strokes);
        String result = before;
        int changedStart = before.length(), edits = 0;
        do {
            int at = result.length() - fix.oldTail.length();
            changedStart = Math.min(changedStart, at);
            result = result.substring(0, at) + fix.newTail;
            working.set(fix.strokeIndex, new DorokTypo.Stroke(fix.replacement, (char) 0, 0));
            edits++;
            fix = dorok.findInText(working, result, windowStart);
        } while (fix != null && (!auto || DorokTypo.automatic(fix)));
        if (auto || edits > 1) {
            original = before.substring(changedStart);
            replacement = result.substring(changedStart);
            candidateStart = end - original.length();
            if (auto) {
                CorrectionBatch.Result batch = CorrectionBatch.apply(replacement, automaticRules);
                replacement = batch.text;
                matchedRules = batch.hits;
            }
            if (edits > 1) {
                suggestedStroke = null;
                combined = true;
            }
            if (combined || !matchedRules.isEmpty()) chipText = replacement;
        }
        return true;
    }

    private void applyExtraVowelRules(String typed) {
        Map<String,String> activeRules = automaticRules;
        List<DorokTypo.ExtraVowelFix> extra = DorokTypo.extraVowelFixes(typed, activeRules);
        if (extra.isEmpty()) return;
        if (extra.size() == 1 && CorrectionBatch.apply(typed, activeRules).hits.isEmpty()) {
            DorokTypo.ExtraVowelFix fix = extra.get(0);
            String candidate = fix.after;
            if (KoreanLexicon.attested(typed) || !KoreanLexicon.attested(candidate)) return;
            // The generator already requires the joined form to beat the spaced form by more than 5.
            // An attested noun with a particle is evidence that the space would also be an error.
            if (!fix.followedByParticle() && autoEligible && suggestedStroke != null && candidateStart == start
                    && candidate.equals(replacement.replace(" ", ""))) return;
            if (DorokTypo.score(candidate) - DorokTypo.score(typed) < (fix.followedByParticle() ? 10.0 : 15.0)) return;
        }
        CorrectionBatch.Result result = CorrectionBatch.apply(extra.get(extra.size() - 1).after, activeRules);
        original = typed;
        replacement = result.text;
        chipText = replacement;
        suggestedStroke = null;
        spelling = null;
        matchedRules = result.hits;
        candidateStart = start;
        autoEligible = true;
    }

    private boolean boundary(String key, String separator, EditorAdapter adapter, InputConnection ic) {
        finishRetype();
        holdCorrectionSlot = false;
        if (!trailing.isEmpty()) resetTrace();
        String typed = edited ? ownedEditedWord(adapter, ic) : TypoEngine.compose(keys.toString());
        boolean ownWord = !typed.isEmpty() && !overflow && start >= 0
                && start + typed.length() == adapter.caretPosition() && !adapter.hasSelection();
        if (ownWord && !catalogOnly) {
            LearnedTypos.recordCompletedWord(context);
            SpellBook.countedWord(context);
        }
        boolean checkStrokes = ownWord && adapter.page() == EditorPolicy.Page.KOREAN
                && (automatic || suggestions);
        boolean deferStrokes = checkStrokes && automatic && (dorok.hasAlternatives()
                || typed.indexOf('ㅜ') >= 0 || typed.indexOf('ㅠ') >= 0);
        String before = checkStrokes ? verifiedTail(adapter, ic, 256) : null;
        if (checkStrokes && before != null && !before.endsWith(typed)) before = null;
        if (ownWord) {
            if (suggestedStroke == null && !combined) evaluate(adapter, ic);
            if (adapter.page() == EditorPolicy.Page.KOREAN) {
                if (replacement == null && typed.endsWith("되") && ("@enter".equals(key) || ".".equals(separator))) {
                    if (before == null) {
                        String snapshot = boundarySnapshot(adapter, ic, 256);
                        if (snapshot != null && snapshot.endsWith(typed)) before = snapshot;
                    }
                    evaluateSentenceEnd(before != null ? before : typed, adapter.caretPosition());
                }
                if (before != null) evaluateKorean(dorok.log, before, typed, adapter.caretPosition());
                else if (spelling == null && !combined && !brokenWordCandidate && automatic && (candidateStart >= start || replacement == null))
                    applyExtraVowelRules(typed);
            }
        }
        int wordEnd = adapter.caretPosition();
        boolean eligible = ownWord && replacement != null && autoEligible
                && (spelling == null || label() != null);
        if (eligible && !checkStrokes && before == null) before = verifiedTail(adapter, ic, original.length());
        if (eligible && before != null && !before.endsWith(original)) before = null;
        if (eligible && (spelling != null || combined || brokenWordCandidate) && before == null && separator.isEmpty()) {
            String snapshot = boundarySnapshot(adapter, ic, original.length());
            if (snapshot != null && snapshot.endsWith(original)) before = snapshot;
        }
        boolean defer = before == null && !separator.isEmpty() && ic != null
                && (eligible || deferStrokes);
        boolean changed = eligible && before != null && apply(adapter, ic, false, before);
        boolean learningSpace = " ".equals(separator) && adapter.page() == EditorPolicy.Page.KOREAN
                && !changed && !defer && LearnedTypos.enabled(context) && learning.awaitingRetype();
        if (learningSpace) learning.beforeKey(retypedText(adapter, ic));
        boolean redraw = adapter.onKey(key);
        if (learningSpace) recordRetype(new FixLearn.Key(Calib.SP, ' ', Float.NaN, Float.NaN), adapter, ic);
        if (defer && adapter.caretPosition() == wordEnd + separator.length()) {
            trailing = separator;
            // The separator can itself become a DOROK stroke. Keep the exact pre-boundary log.
            List<DorokTypo.Stroke> strokes = checkStrokes ? new java.util.ArrayList<>(dorok.log) : Collections.emptyList();
            scheduleBoundary(adapter, ic, strokes, typed, wordEnd, separator);
            return redraw;
        }
        if (changed && !separator.isEmpty()) {
            undoOriginal += separator;
            undoReplacement += separator;
            undoEnd += separator.length();
        } else if (changed) {
            undoOriginal = undoReplacement = null;
        }
        if (!changed && label() != null && !separator.isEmpty()) {
            trailing = separator;
        } else resetTrace(learningSpace && learning.awaitingRetype());
        if (ownWord && !separator.isEmpty()) {
            completedSuffix = changed ? undoReplacement : typed + separator;
            completedEnd = adapter.caretPosition();
        }
        return redraw;
    }

    /** A remote editor can report its previous composition until it receives the separator. */
    private void scheduleBoundary(EditorAdapter adapter, InputConnection ic, List<DorokTypo.Stroke> strokes,
                                  String typed, int wordEnd, String separator) {
        pendingBoundary = true;
        pendingPreview = () -> {
            pendingBoundary = false;
            pendingPreview = null;
            if (adapter.caretPosition() == wordEnd + separator.length() && !adapter.hasSelection()) {
                String before = boundarySnapshot(adapter, ic, 256 + separator.length());
                if (before != null && before.endsWith(typed + separator)) {
                    if (adapter.page() == EditorPolicy.Page.KOREAN)
                        evaluateKorean(strokes, before.substring(0, before.length() - separator.length()), typed, wordEnd);
                    if (replacement != null && autoEligible) apply(adapter, ic, false, before);
                } else resetTrace();
            } else resetTrace();
            if (onPreview != null) onPreview.run();
        };
        previewHandler.postDelayed(pendingPreview, 110);
    }

    private boolean spellingCanAutoApply(String word, InputConnection ic) {
        // The bare form can also be the verb 배다 as in '냄새가 배게'. Preserve ambiguous
        // running prose and let the user tap the candidate; the noun with a particle is explicit.
        if (!"배게".equals(word) || start == 0) return true;
        if (ic == null) return false;
        int lookback = Math.min(start, 32);
        CharSequence tail = ic.getTextBeforeCursor(lookback + word.length(), 0);
        if (tail == null || tail.length() != lookback + word.length()) return false;
        String before = tail.subSequence(0, lookback).toString();
        int end = before.length();
        while (end > 0 && (before.charAt(end - 1) == ' ' || before.charAt(end - 1) == '\t')) end--;
        if (end == 0) return lookback == start;
        if ("\n.!?…".indexOf(before.charAt(end - 1)) >= 0) return true;
        int index = end;
        while (index > 0 && Character.isLetter(before.charAt(index - 1))) index--;
        switch (before.substring(index, end)) {
            case "새": case "이": case "그": case "저": case "내": case "제": case "우리":
            case "푹신한": case "부드러운": case "딱딱한": case "낮은": case "높은": return true;
            default: return false;
        }
    }

    private boolean apply(EditorAdapter adapter, InputConnection ic, boolean manual) {
        int limit = original.length() + trailing.length();
        String before = verifiedTail(adapter, ic, limit);
        if (before == null || !before.endsWith(original + trailing)) before = boundarySnapshot(adapter, ic, limit);
        return apply(adapter, ic, manual, before);
    }

    private boolean apply(EditorAdapter adapter, InputConnection ic, boolean manual, String before) {
        String oldValue = original + trailing;
        String newValue = replacement + trailing;
        boolean matchesAnchor = candidateStart >= 0 && candidateStart + oldValue.length() == adapter.caretPosition();
        boolean success = matchesAnchor && replace(adapter, ic, oldValue, newValue, before);
        if (success) {
            undoOriginal = oldValue;
            undoReplacement = newValue;
            undoTime = SystemClock.uptimeMillis();
            undoEnd = adapter.caretPosition();
            undoSpelling = spelling;
            if (spelling != null) {
                if (!catalogOnly) SpellBook.accepted(context, spelling);
                if (!manual) showApplied(replacement);
            }
            if (!manual && brokenWordCandidate) showApplied(replacement);
            if (!manual) for (String rule : matchedRules) LearnedTypos.recordAutoCorrection(context, rule);
            if (!manual) recordAutomaticTouches();
            if (manual && spelling == null) {
                if (suggestedStroke != null) recordAcceptedTouch(suggestedStroke);
                else confirmedNeighbor = verifiedNeighbor();
            }
        }
        dorok.log.clear();
        resetTrace();
        return success;
    }

    private void recordAcceptedTouch(DorokTypo.Stroke stroke) {
        recordCorrectedTouch(stroke, stroke.alternate);
    }

    private void recordAutomaticTouches() {
        if (splitKeyboard || !TouchLearning.enabled(context) || dorok.log.isEmpty()) return;
        List<Character> typed = FixLearn.keys(original);
        List<Character> corrected = FixLearn.keys(replacement);
        int end = dorok.log.size();
        if (" ".equals(trailing) && dorok.log.get(end - 1).c == ' ') end--;
        int first = end - typed.size();
        boolean recorded = false;
        if (first >= 0 && typed.size() == corrected.size()) {
            for (int i = 0; i < typed.size(); i++) {
                char was = typed.get(i), want = corrected.get(i);
                if (dorok.log.get(first + i).c != was) return;
                if (was == want) continue;
                String from = FixLearn.idOf(was), to = FixLearn.idOf(want);
                if (from == null || to == null || (!from.equals(to) && !FixLearn.adjacent(from, to))) return;
            }
            for (int i = 0; i < typed.size(); i++) {
                if (!typed.get(i).equals(corrected.get(i)))
                    recorded |= recordCorrectedTouch(dorok.log.get(first + i), corrected.get(i));
            }
        } else if (suggestedStroke != null) {
            recorded = recordCorrectedTouch(suggestedStroke, suggestedStroke.alternate);
        }
        if (recorded) Calib.discardPending();
    }

    private boolean recordCorrectedTouch(DorokTypo.Stroke stroke, char intended) {
        if (stroke.revision < 0 || !TouchLearning.enabled(context)
                || stroke.revision != TouchLearning.revision(context)
                || SystemClock.uptimeMillis() - stroke.time > 15000) return false;
        EditorPolicy.Page page = EditorPolicy.Page.KOREAN;
        int wanted = TouchGeometry.index(page, String.valueOf(intended));
        int actual = TouchGeometry.index(page, String.valueOf(stroke.c));
        if (wanted == actual) return false;
        return TouchHistory.record(context, page, stroke.landscape, wanted, actual,
                stroke.x, stroke.y, TouchHistory.Source.CORRECTION);
    }

    private boolean delete(EditorAdapter adapter, InputConnection ic) {
        String before = edited ? ownedEditedWord(adapter, ic) : TypoEngine.compose(keys.toString());
        if (adapter.page() != EditorPolicy.Page.KOREAN
                || before.isEmpty() || !trailing.isEmpty() || adapter.hasSelection() || start < 0
                || start + before.length() != adapter.caretPosition() || !suffixMatches(ic, before)) {
            clear();
            return adapter.onKey("@backspace");
        }
        boolean learn = !catalogOnly && LearnedTypos.enabled(context);
        if (learn) {
            learning.beforeBackspace(before);
            learningStart = start;
        }
        edited = true;
        boolean composing = adapter.composing();
        boolean redraw = adapter.onKey("@backspace");
        int newEnd = adapter.caretPosition();
        if (newEnd < 0 && !composing) newEnd = start + before.length() - 1;
        if (newEnd < start) { clear(); return redraw; }
        String remaining = ownedEditedWord(adapter, ic);
        dorok.retainAfterDelete(before, remaining, newEnd - start);
        if (keys.length() > 0) keys.setLength(keys.length() - 1);
        if (!TypoEngine.compose(keys.toString()).equals(remaining)) brokenTraceValid = false;
        if (newEnd == start) {
            // A replacement typed from the beginning has its own touch evidence. Continue the
            // original FixLearn deletion episode independently so it can still learn the pair.
            edited = false;
            brokenTraceValid = true;
            keys.setLength(0);
        }
        if (!composing) awaitedDeleteCaret = newEnd;
        neighbors.keySet().removeIf(i -> i >= keys.length());
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        spelling = null;
        autoEligible = false;
        combined = false;
        brokenWordCandidate = false;
        if (suggestions && newEnd > start) scheduleDorok(adapter, ic, null, false);
        return redraw;
    }

    // Backspace in the live composer can leave a different syllable split from replaying its raw prefix.
    // Only inspect the short word whose start was anchored by this IME, after a user initiated an edit.
    private String ownedEditedWord(EditorAdapter adapter, InputConnection ic) {
        int len = adapter.caretPosition() - start;
        if (start < 0 || len <= 0 || len > MAX_KEYS || ic == null || adapter.hasSelection()) return "";
        CharSequence word = ic.getTextBeforeCursor(len, 0);
        if (word == null || word.length() != len) return "";
        for (int i = 0; i < len; i++) if (!Character.isLetter(word.charAt(i))) return "";
        return word.toString();
    }

    private String retypedText(EditorAdapter adapter, InputConnection ic) {
        if (learningStart < 0 || ic == null || adapter.hasSelection()) return null;
        int length = adapter.caretPosition() - learningStart;
        if (length < 0 || length > MAX_KEYS) return null;
        if (length == 0) return "";
        CharSequence word = ic.getTextBeforeCursor(length, 0);
        return word != null && word.length() == length ? word.toString() : null;
    }

    private void recordRetype(FixLearn.Key key, EditorAdapter adapter, InputConnection ic) {
        FixLearn.Result learned = learning.key(key, retypedText(adapter, ic));
        if (learned != null) pendingRetype = learned;
        if (!learning.awaitingRetype()) learningStart = -1;
    }

    void finishRetype() {
        FixLearn.Result confirmed = pendingRetype;
        pendingRetype = null;
        if (confirmed != null) LearnedTypos.recordRetype(context, confirmed);
    }

    void discardRetype() { pendingRetype = null; }

    private static boolean suffixMatches(InputConnection ic, String text) {
        if (ic == null || text.isEmpty()) return false;
        CharSequence before = ic.getTextBeforeCursor(text.length(), 0);
        return before != null && text.contentEquals(before);
    }

    /** Only a single confirmed bottom-row-to-space change supplies a target for touch learning. */
    private String verifiedNeighbor() {
        if (neighbors.size() != 1) return null;
        Map.Entry<Integer, String> neighbor = neighbors.entrySet().iterator().next();
        String intended = neighbor.getValue();
        if (!" ".equals(intended)) return null;
        StringBuilder alternate = new StringBuilder(keys);
        alternate.setCharAt(neighbor.getKey(), intended.charAt(0));
        return TypoEngine.compose(alternate.toString()).equals(replacement) ? "@space" : null;
    }

    private static String verifiedTail(EditorAdapter adapter, InputConnection ic, int limit) {
        if (ic == null || adapter.hasSelection() || adapter.caretPosition() < 0) return null;
        CharSequence before = ic.getTextBeforeCursor(Math.min(limit, adapter.caretPosition()), 0);
        if (before == null) return null;
        CharSequence selected = ic.getSelectedText(0);
        return selected != null && selected.length() != 0 ? "" : before.toString();
    }

    private static String boundarySnapshot(EditorAdapter adapter, InputConnection ic, int limit) {
        ExtractedText snapshot = extract(ic, limit);
        String tail = tailAtCaret(snapshot, adapter.caretPosition(), limit);
        return tail != null ? tail : verifiedTail(adapter, ic, limit);
    }

    private static ExtractedText extract(InputConnection ic, int limit) {
        if (ic == null) return null;
        ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = limit;
        request.hintMaxLines = 3;
        return ic.getExtractedText(request, 0);
    }

    private static String tailAtCaret(ExtractedText snapshot, int caret, int limit) {
        if (snapshot == null || snapshot.text == null || snapshot.partialStartOffset >= 0) return null;
        int end = snapshot.selectionEnd;
        if (end < 0 || end > snapshot.text.length() || snapshot.selectionStart != end
                || snapshot.startOffset + end != caret) return null;
        return snapshot.text.subSequence(Math.max(0, end - limit), end).toString();
    }

    // An editor can report a previous caret after several key events, without a composing span.
    // Accept the later live state only if both the absolute caret and our own word still match.
    boolean ownsCurrentSelection(EditorAdapter adapter, InputConnection ic) {
        if (adapter.hasSelection() || adapter.caretPosition() < 0) return false;
        String expected;
        if (completedSuffix != null && adapter.caretPosition() == completedEnd) {
            // IMEs receive intermediate selection updates for the suffix delete / replacement /
            // separator even after the full transaction. This is also the anchor for the next word.
            expected = completedSuffix;
        } else if (undoReplacement != null && adapter.caretPosition() == undoEnd) {
            expected = undoReplacement;
        } else {
            if (start < 0 || keys.length() == 0 || edited || overflow) return false;
            expected = TypoEngine.compose(keys.toString()) + trailing;
            if (start + expected.length() != adapter.caretPosition()) return false;
        }
        return expected.equals(tailAtCaret(extract(ic, expected.length()), adapter.caretPosition(), expected.length()));
    }

    boolean anchorReportedComposition(InputConnection ic, int cursor, int spanStart, int spanEnd) {
        // Some web editors do not implement extracted text when first focused. Their first
        // composing acknowledgement supplies the absolute end missing from EditorInfo.
        if (start >= 0 || keys.length() == 0 || edited || overflow || cursor < 1
                || spanEnd != cursor || spanStart != cursor - 1) return false;
        String word = TypoEngine.compose(keys.toString());
        if (cursor < word.length() || !suffixMatches(ic, word)) return false;
        start = cursor - word.length();
        return true;
    }

    private static void recoverCaret(EditorAdapter adapter, InputConnection ic) {
        ExtractedText snapshot = extract(ic, MAX_KEYS);
        if (snapshot != null && snapshot.text != null && snapshot.partialStartOffset < 0
                && snapshot.startOffset >= 0 && snapshot.selectionStart == snapshot.selectionEnd
                && snapshot.selectionEnd >= 0 && snapshot.selectionEnd <= snapshot.text.length()) {
            adapter.replacementCommitted(snapshot.startOffset + snapshot.selectionEnd);
        }
    }

    boolean undo(EditorAdapter adapter, InputConnection ic) {
        if (undoReplacement == null || undoEnd != adapter.caretPosition()
                || SystemClock.uptimeMillis() - undoTime > 15000) return false;
        int limit = undoReplacement.length();
        String before = verifiedTail(adapter, ic, limit);
        if (before == null || !before.endsWith(undoReplacement)) before = boundarySnapshot(adapter, ic, limit);
        if (!replace(adapter, ic, undoReplacement, undoOriginal, before)) return false;
        if (!catalogOnly && undoSpelling != null) SpellBook.undone(context, undoSpelling);
        clear();
        return true;
    }

    /** DOROK Typo.replaceTail finishes composition before batching a suffix delete and commit. */
    static boolean replace(EditorAdapter adapter, InputConnection ic, String expected, String replacement, String before) {
        int end = adapter.caretPosition();
        if (ic == null || expected.isEmpty() || end < expected.length() || adapter.hasSelection()) return false;
        if (before == null || !before.endsWith(expected)) return false;
        int from = end - expected.length();
        adapter.flush();
        ic.beginBatchEdit();
        try {
            if (!ic.deleteSurroundingText(expected.length(), 0)) return false;
            if (!replacement.isEmpty() && !ic.commitText(replacement, 1)) {
                adapter.replacementCommitted(ic.commitText(expected, 1) ? end : -1);
                return false;
            }
            adapter.replacementCommitted(from + replacement.length());
            return true;
        } finally {
            ic.endBatchEdit();
        }
    }
}
