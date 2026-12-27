package com.petros.ireview.viewer;

import com.intellij.diff.comparison.ComparisonManager;
import com.intellij.diff.comparison.ComparisonPolicy;
import com.intellij.diff.comparison.DiffTooBigException;
import com.intellij.diff.fragments.LineFragment;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;

import java.util.ArrayList;
import java.util.List;

/** The changed ranges between two sides, computed in the IDE by its own diff ({@link ComparisonManager}). */
final class Comparisons {
    private Comparisons() {}

    /** Under a cancellable read action its indicator stops the diff, so a write action never waits for a big one. */
    static List<Hunk> hunks(List<String> left, List<String> right) {
        ProgressIndicator running = ProgressManager.getGlobalProgressIndicator();
        return hunks(left, right, running != null ? running : new EmptyProgressIndicator());
    }

    /** In git's form; a diff too big for the IDE is one range over the middle that differs. */
    static List<Hunk> hunks(List<String> left, List<String> right, ProgressIndicator indicator) {
        List<LineFragment> fragments;
        try {
            fragments = ComparisonManager.getInstance().compareLines(Texts.joined(left), Texts.joined(right), ComparisonPolicy.DEFAULT, indicator);
        } catch (DiffTooBigException e) {
            return HunkEdit.lineDiff(left, right);
        }
        List<Hunk> out = new ArrayList<>(fragments.size());
        for (LineFragment f : fragments) {
            int s1 = f.getStartLine1(), e1 = Math.min(f.getEndLine1(), left.size());
            int s2 = f.getStartLine2(), e2 = Math.min(f.getEndLine2(), right.size());
            if (e1 - s1 <= 0 && e2 - s2 <= 0) continue;
            out.add(new Hunk(s1 + 1, Math.max(0, e1 - s1), s2 + 1, Math.max(0, e2 - s2)));
        }
        return out;
    }
}
