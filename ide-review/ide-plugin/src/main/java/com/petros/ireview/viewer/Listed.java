package com.petros.ireview.viewer;

/** A file of the diff as the tree lists it. */
record Listed(DiffFile file) implements FileTree.Item {
    @Override public String path() { return file.path(); }

    @Override public String status() {
        return switch (file.status()) {
            case ADDED -> "A";
            case DELETED -> "D";
            case RENAMED -> "R";
            case MODIFIED -> "M";
        };
    }

    @Override public int added() { return file.added(); }

    @Override public int removed() { return file.removed(); }

    @Override public boolean quiet() { return file.quiet(); }

    @Override public String kind() { return file.kind() == null ? "" : file.kind(); }
}
