package com.petros.ireview;

import com.intellij.diff.DiffManager;
import com.intellij.diff.DiffRequestFactory;
import com.intellij.diff.InvalidDiffRequestException;
import com.intellij.diff.merge.MergeRequest;
import com.intellij.diff.merge.MergeResult;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Opens the platform's three-way merge for a file the step left with conflict markers.
 *
 * <p>The three sides are the snapshot files {@code current.json} names: yours (the file before
 * the step), the file after the step before, and the file after this step. The command writes
 * no unmerged index entries, so the merge is built from these files and not from git. The
 * result goes into the user's file, through its document; the index is never written.
 */
final class AdoptMerge {

    private AdoptMerge() {}

    /** The titles of the three panes, left to right. */
    static List<String> titles(AdoptState state, AdoptState.FileChange file) {
        int k = state.current().step();
        int before = state.current().from() - 1;
        return List.of("Yours, before step " + k,
            before == 0 ? "The base" : "After step " + before,
            "Step " + k + ": " + state.current().name());
    }

    static void open(Project project, Path root, AdoptState state, AdoptState.FileChange file, Runnable afterApply) {
        if (!file.needsMerge()) return;
        VirtualFile output = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root.resolve(file.path()));
        if (output == null) {
            Messages.showWarningDialog(project, file.path() + " is not in the working tree.", "Adopt");
            return;
        }
        byte[] ours;
        byte[] base;
        byte[] theirs;
        try {
            ours = Files.readAllBytes(Path.of(file.ours()));
            base = Files.readAllBytes(Path.of(file.base()));
            theirs = Files.readAllBytes(Path.of(file.theirs()));
        } catch (IOException e) {
            Messages.showWarningDialog(project, "The step's snapshot files are gone: " + e.getMessage()
                + "\nResolve the markers in the file by hand.", "Adopt");
            return;
        }
        try {
            MergeRequest request = DiffRequestFactory.getInstance().createMergeRequest(project, output,
                List.of(ours, base, theirs), "Step " + state.current().step() + ": " + file.path(),
                titles(state, file), result -> {
                    if (result == MergeResult.CANCEL) {
                        // The dialog put the file's text back, which took the tints away.
                        AdoptService.get(project).fire();
                        return;
                    }
                    // The merge wrote the document; the command reads the file on disk.
                    Document doc = FileDocumentManager.getInstance().getDocument(output);
                    if (doc != null) FileDocumentManager.getInstance().saveDocument(doc);
                    afterApply.run();
                });
            DiffManager.getInstance().showMerge(project, request);
        } catch (InvalidDiffRequestException e) {
            Messages.showWarningDialog(project, "The merge cannot open: " + e.getMessage(), "Adopt");
        }
    }
}
