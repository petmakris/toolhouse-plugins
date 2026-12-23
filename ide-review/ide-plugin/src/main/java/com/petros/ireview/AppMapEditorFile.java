package com.petros.ireview;

import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.contents.DocumentContent;
import com.intellij.diff.contents.FileContent;
import com.intellij.diff.requests.ContentDiffRequest;
import com.intellij.diff.requests.DiffRequest;
import com.intellij.diff.tools.util.DiffDataKeys;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorWithTextEditors;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;

import java.util.List;

/**
 * The file on disk that an editor tab shows. A plain tab shows its own file. A diff tab (a commit's, the changes
 * view's, a pull request's) is a virtual file of its own, such as "Commit: FeatureToggles.java"; the file it compares
 * is found through the diff's text editors and its contents. A file the diff shows that is no longer on disk has none.
 */
final class AppMapEditorFile {

    private AppMapEditorFile() {}

    /** The file Cmd+Shift+M is pressed on: the diff side that has the focus first, then the selected tab. */
    static VirtualFile of(Project project, AnActionEvent e) {
        VirtualFile f = onDisk(e.getData(DiffDataKeys.CURRENT_CONTENT));
        if (f == null) f = onDisk(e.getData(DiffDataKeys.DIFF_REQUEST));
        if (f == null) f = onDisk(e.getData(CommonDataKeys.VIRTUAL_FILE));
        if (f == null) f = of(FileEditorManager.getInstance(project).getSelectedEditor());
        return f;
    }

    /** The file on disk a tab shows, or null. */
    static VirtualFile of(FileEditor editor) {
        if (editor == null) return null;
        VirtualFile own = onDisk(editor.getFile());
        if (own != null) return own;
        if (editor instanceof FileEditorWithTextEditors withEditors) {
            List<? extends Editor> embedded = withEditors.getEmbeddedEditors();
            // The right side last seen is the current version in a commit diff; both sides name the same file otherwise.
            for (int i = embedded.size() - 1; i >= 0; i--) {
                VirtualFile f = onDisk(FileDocumentManager.getInstance().getFile(embedded.get(i).getDocument()));
                if (f != null) return f;
            }
        }
        return null;
    }

    private static VirtualFile onDisk(DiffRequest request) {
        if (!(request instanceof ContentDiffRequest content)) return null;
        List<DiffContent> contents = content.getContents();
        for (int i = contents.size() - 1; i >= 0; i--) {
            VirtualFile f = onDisk(contents.get(i));
            if (f != null) return f;
        }
        return null;
    }

    private static VirtualFile onDisk(DiffContent content) {
        if (content instanceof FileContent fc) return onDisk(fc.getFile());
        if (content instanceof DocumentContent dc) {
            VirtualFile f = onDisk(FileDocumentManager.getInstance().getFile(dc.getDocument()));
            return f != null ? f : onDisk(dc.getHighlightFile());
        }
        return null;
    }

    /** The file itself when it is on disk; for a past revision of a file, the file at the same path, if it exists. */
    private static VirtualFile onDisk(VirtualFile f) {
        if (f == null) return null;
        if (f.isInLocalFileSystem()) return f.getParent() == null ? null : f;
        String path = f.getPath();
        if (path.isEmpty() || !path.startsWith("/") && !(path.length() > 2 && path.charAt(1) == ':')) return null;
        return LocalFileSystem.getInstance().findFileByPath(path);
    }
}
