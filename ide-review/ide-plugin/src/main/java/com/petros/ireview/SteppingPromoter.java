package com.petros.ireview;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPromoter;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One key pair for "next" and "previous" of what is in front of the user. A keymap may put the walkthrough's step on the
 * same key as the stock next difference, next occurrence and next change; this says which goes first. The IDE runs the
 * first one that is enabled, so one with nothing to step through is skipped.
 */
public final class SteppingPromoter implements ActionPromoter {

    private static final List<String> STEP = List.of(WalkthroughActions.NEXT_ID, WalkthroughActions.PREV_ID);
    private static final List<String> DIFF = List.of("NextDiff", "PreviousDiff");
    private static final List<String> FOUND = List.of("NextOccurence", "PreviousOccurence");
    private static final List<String> CHANGE = List.of("VcsShowNextChangeMarker", "VcsShowPrevChangeMarker");

    @Override
    public List<AnAction> promote(@NotNull List<? extends AnAction> actions, @NotNull DataContext context) {
        ActionManager manager = ActionManager.getInstance();
        Project project = CommonDataKeys.PROJECT.getData(context);
        List<String> ids = new ArrayList<>();
        for (AnAction a : actions) ids.add(String.valueOf(manager.getId(a)));
        List<String> order = order(ids, PlatformDataKeys.TOOL_WINDOW.getData(context) != null,
            project != null && !project.isDisposed() && AdoptService.get(project).ownsKeys());
        List<AnAction> out = new ArrayList<>();
        for (String id : order) out.add(actions.get(ids.indexOf(id)));
        return out;
    }

    /** The ids to put in front, in order; empty for a key that has no walkthrough step on it, which stays as the IDE has it. */
    static List<String> order(List<String> ids, boolean inToolWindow, boolean adopting) {
        if (ids.stream().noneMatch(STEP::contains)) return List.of();
        List<List<String>> first = inToolWindow ? List.of(FOUND, DIFF, STEP, CHANGE)
            : adopting ? List.of(STEP, DIFF, FOUND, CHANGE)
            : List.of(DIFF, STEP, FOUND, CHANGE);
        return ids.stream().distinct().filter(id -> rank(first, id) >= 0)
            .sorted(Comparator.comparingInt(id -> rank(first, id))).toList();
    }

    private static int rank(List<List<String>> order, String id) {
        for (int i = 0; i < order.size(); i++) if (order.get(i).contains(id)) return i;
        return -1;
    }
}
