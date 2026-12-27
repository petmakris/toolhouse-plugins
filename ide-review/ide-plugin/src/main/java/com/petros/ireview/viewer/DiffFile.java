package com.petros.ireview.viewer;

/**
 * One changed file of a diff, as a source lists it. {@code id} names it in its source ({@code file:<n>} for a web-diff
 * session, the path for git). The counts leave imports out; a quiet file changed only its imports.
 */
public record DiffFile(String id, String path, String oldPath, Status status, String kind,
                       int added, int removed, boolean quiet, boolean binary) {

    public enum Status {
        MODIFIED, ADDED, DELETED, RENAMED;

        /** git's letter: M, A, D, R (C and T count as A and M, as push.py has them). */
        public static Status of(String letter) {
            return switch (letter.isEmpty() ? 'M' : letter.charAt(0)) {
                case 'A', 'C' -> ADDED;
                case 'D' -> DELETED;
                case 'R' -> RENAMED;
                default -> MODIFIED;
            };
        }
    }

    /** An added or deleted file has the whole width in one editor. */
    public boolean whole() {
        return status == Status.ADDED || status == Status.DELETED;
    }

    public String name() {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    public String folder() {
        int cut = path.lastIndexOf('/');
        return cut < 0 ? "" : path.substring(0, cut);
    }
}
