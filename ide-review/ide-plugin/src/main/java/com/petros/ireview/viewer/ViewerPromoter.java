package com.petros.ireview.viewer;

import com.intellij.openapi.actionSystem.ActionPromoter;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DataContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * While the diff viewer has the focus, its own actions go first on the keys they share with the IDE's (⌘0, ⇧⌘F12,
 * ⌘+, ⌘− and next and previous difference). Registered last, so it is the promoter that decides.
 */
public final class ViewerPromoter implements ActionPromoter {
    @Override public List<AnAction> promote(@NotNull List<? extends AnAction> actions, @NotNull DataContext context) {
        if (context.getData(DiffViewer.KEY) == null) return List.of();
        List<AnAction> mine = new ArrayList<>();
        for (AnAction a : actions) if (a instanceof ViewerActions.InViewer) mine.add(a);
        return mine;
    }
}
