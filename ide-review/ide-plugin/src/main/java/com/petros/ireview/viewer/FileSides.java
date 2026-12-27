package com.petros.ireview.viewer;

import com.intellij.openapi.vfs.VirtualFile;

import java.util.List;

/**
 * One file's two sides, as {@link DiffPanes} shows them. The right side is {@code rightFile}'s own document when the
 * diff is of the files on disk, so typing, highlighting, undo and saving are the IDE's; otherwise it is {@code right},
 * read-only. {@code hunks} are git's changed ranges, or null to compute them in the IDE from the two texts.
 */
public record FileSides(DiffFile file, String left, String right, VirtualFile rightFile, List<Hunk> hunks,
                        String language, boolean binary) {

    /** The right side is the real file and follows its document. */
    public boolean live() {
        return rightFile != null;
    }
}
