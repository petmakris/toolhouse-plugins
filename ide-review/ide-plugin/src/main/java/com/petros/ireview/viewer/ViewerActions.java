package com.petros.ireview.viewer;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/**
 * The diff viewer's actions. {@link Open} opens the viewer, or brings it to the front. The others act on the viewer
 * that has the focus and are off everywhere else; they share the keys of the IDE's own actions ({@code use-shortcut-of}
 * in plugin.xml), and {@link ViewerPromoter} puts them first while the viewer has the focus.
 */
public final class ViewerActions {
    public static final String OPEN_ID = "com.petros.ireview.viewer.Open";
    public static final String FILES_ID = "com.petros.ireview.viewer.Files";
    public static final String PREVIOUS_FILE_ID = "com.petros.ireview.viewer.PreviousFile";
    public static final String NEXT_FILE_ID = "com.petros.ireview.viewer.NextFile";
    public static final String SEEN_ID = "com.petros.ireview.viewer.Seen";
    public static final String NEXT_CHANGE_ID = "com.petros.ireview.viewer.NextChange";
    public static final String PREVIOUS_CHANGE_ID = "com.petros.ireview.viewer.PreviousChange";
    public static final String BIGGER_ID = "com.petros.ireview.viewer.Bigger";
    public static final String SMALLER_ID = "com.petros.ireview.viewer.Smaller";
    public static final String FULL_ID = "com.petros.ireview.viewer.FullScreen";

    private ViewerActions() {}

    public static final class Open extends DumbAwareAction {
        @Override public void actionPerformed(@NotNull AnActionEvent e) {
            Project p = e.getProject();
            if (p != null) ViewerService.get(p).open();
        }

        @Override public void update(@NotNull AnActionEvent e) {
            e.getPresentation().setEnabled(e.getProject() != null);
        }

        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    }

    /** An action of the viewer that has the focus; off, and so skipped by the key, everywhere else. */
    public abstract static class InViewer extends DumbAwareAction {
        abstract void run(DiffViewer viewer);

        @Override public void actionPerformed(@NotNull AnActionEvent e) {
            DiffViewer v = e.getData(DiffViewer.KEY);
            if (v != null) run(v);
        }

        @Override public void update(@NotNull AnActionEvent e) {
            boolean on = e.getData(DiffViewer.KEY) != null;
            e.getPresentation().setEnabledAndVisible(on);
        }

        @Override public @NotNull ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
    }

    public static final class Files extends InViewer {
        @Override void run(DiffViewer v) { v.toggleTree(); }
    }

    public static final class PreviousFile extends InViewer {
        @Override void run(DiffViewer v) { v.nextFile(-1); }
    }

    public static final class NextFile extends InViewer {
        @Override void run(DiffViewer v) { v.nextFile(1); }
    }

    public static final class Seen extends InViewer {
        @Override void run(DiffViewer v) { v.markSeen(); }
    }

    public static final class NextChange extends InViewer {
        @Override void run(DiffViewer v) { v.step(1); }
    }

    public static final class PreviousChange extends InViewer {
        @Override void run(DiffViewer v) { v.step(-1); }
    }

    public static final class Bigger extends InViewer {
        @Override void run(DiffViewer v) { v.bigger(1); }
    }

    public static final class Smaller extends InViewer {
        @Override void run(DiffViewer v) { v.bigger(-1); }
    }

    public static final class FullScreen extends InViewer {
        @Override void run(DiffViewer v) { v.toggleFull(); }
    }
}
