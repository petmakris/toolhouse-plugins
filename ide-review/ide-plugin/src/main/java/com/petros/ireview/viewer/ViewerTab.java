package com.petros.ireview.viewer;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import java.beans.PropertyChangeListener;

/** The editor tab that holds the {@link DiffViewer}; closing the tab disposes it, with its editors and connections. */
final class ViewerTab extends UserDataHolderBase implements FileEditor {
    private final ViewerFile file;
    private final DiffViewer viewer;

    ViewerTab(Project project, ViewerFile file) {
        this.file = file;
        this.viewer = new DiffViewer(project);
        Disposer.register(this, viewer);
    }

    DiffViewer viewer() {
        return viewer;
    }

    @Override public @NotNull JComponent getComponent() { return viewer; }

    @Override public JComponent getPreferredFocusedComponent() { return viewer.focusTarget(); }

    @Override public @NotNull String getName() { return "Diff Viewer"; }

    @Override public void setState(@NotNull FileEditorState state) {}

    @Override public boolean isModified() { return false; }

    @Override public boolean isValid() { return true; }

    @Override public void addPropertyChangeListener(@NotNull PropertyChangeListener listener) {}

    @Override public void removePropertyChangeListener(@NotNull PropertyChangeListener listener) {}

    @Override public VirtualFile getFile() { return file; }

    @Override public void dispose() {}
}
