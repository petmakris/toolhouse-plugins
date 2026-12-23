package com.petros.ireview;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.NotNull;

/** Opens the shortcuts page over the whole window, or closes it. */
public final class ShowShortcutsAction extends AnAction implements DumbAware {
    static final String ID = "com.petros.ireview.ShowShortcuts";

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        if (e.getProject() != null) ShortcutsOverlay.toggle(e.getProject());
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setEnabled(e.getProject() != null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
