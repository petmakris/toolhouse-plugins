package com.petros.ireview.viewer;

import com.intellij.openapi.components.Service;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/** The project's one diff viewer tab: opening it again brings the same tab to the front. */
@Service(Service.Level.PROJECT)
public final class ViewerService {
    private final Project project;
    private final ViewerFile file = new ViewerFile();

    public ViewerService(@NotNull Project project) {
        this.project = project;
    }

    public static ViewerService get(@NotNull Project project) {
        return project.getService(ViewerService.class);
    }

    /** Opens the tab, or brings it to the front, and gives it the focus. */
    public DiffViewer open() {
        var editors = FileEditorManager.getInstance(project).openFileEditor(new com.intellij.openapi.fileEditor.OpenFileDescriptor(project, file), true);
        for (FileEditor e : editors) if (e instanceof ViewerTab t) return t.viewer();
        return null;
    }

    /** The viewer while its tab is open, else null. */
    public DiffViewer viewer() {
        for (FileEditor e : FileEditorManager.getInstance(project).getEditors(file)) if (e instanceof ViewerTab t) return t.viewer();
        return null;
    }

    public ViewerFile file() {
        return file;
    }
}
