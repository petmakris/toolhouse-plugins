package com.petros.ireview.viewer;

import com.intellij.openapi.Disposable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Where a diff's files come from: a /web-diff session of the webcompanion daemon ({@link WebDiffSource}), or git with
 * no Claude session ({@link GitDiffSource}). Both answer off the UI thread and tell their listeners when the files changed.
 */
public interface DiffSource extends Disposable {
    enum Kind {
        /** The files on disk: the right side is the project's own documents. */
        LIVE,
        /** Two commits: both sides are read-only texts. */
        REVISIONS,
        /** A pull request, read-only, with its number and address. */
        PULL_REQUEST
    }

    Kind kind();

    /** What the right side is, for the bar: "Live", a pull request's "#12", or a short commit. */
    String label();

    /** The pull request's address, or null. */
    String link();

    /** The checkout the paths are relative to. */
    String checkout();

    /** True when a comment on a line reaches a Claude session. */
    boolean comments();

    /** The changed files, in path order. */
    CompletableFuture<List<DiffFile>> files();

    /**
     * Both views of the files: {@code all} is every change since the base; {@code unstaged} is only what is not staged,
     * against what is, or null when the source has no such view (a pull request, two commits). The ids of the unstaged
     * files start with {@link #UNSTAGED}.
     */
    record Listing(List<DiffFile> all, List<DiffFile> unstaged) {}

    String UNSTAGED = "unstaged:";

    default CompletableFuture<Listing> listing() {
        return files().thenApply(all -> new Listing(all, null));
    }

    /**
     * What the file's content is now, as the last {@link #files()} saw it: a file marked seen is unseen again once this
     * changes. "" when not known, and then the file is never seen.
     */
    default String version(DiffFile file) { return ""; }

    /** Both sides of one file. */
    CompletableFuture<FileSides> load(DiffFile file);

    void addListener(Listener listener);

    void removeListener(Listener listener);

    interface Listener {
        /** The list of files or the content of some changed; the paths that did, when known, else empty. */
        void filesChanged(List<String> paths);
    }
}
