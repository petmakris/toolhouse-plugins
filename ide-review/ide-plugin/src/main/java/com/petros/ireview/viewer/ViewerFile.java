package com.petros.ireview.viewer;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.ex.FakeFileType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/** The editor tab of the diff viewer: one per project, never saved, never reopened after a restart. */
public final class ViewerFile extends LightVirtualFile {
    static final FileType TYPE = new FakeFileType() {
        @Override public @NotNull String getName() { return "Diff Viewer"; }

        @Override public @NotNull String getDescription() { return "The diff viewer of Claude IDE Review"; }

        @Override public boolean isMyFileType(@NotNull VirtualFile file) { return file instanceof ViewerFile; }

        @Override public Icon getIcon() { return AllIcons.Actions.Diff; }
    };

    public ViewerFile() {
        super("Diff Viewer", TYPE, "");
        setWritable(false);
    }
}
