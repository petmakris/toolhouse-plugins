package com.petros.ireview.viewer;

/** The old text is on the left, the new one on the right. */
public enum Side {
    LEFT, RIGHT;

    public Side other() {
        return this == LEFT ? RIGHT : LEFT;
    }

    /** The word an anchor uses for the side: {@code <path>:old|new:<line>}. */
    public String anchorWord() {
        return this == LEFT ? "old" : "new";
    }
}
