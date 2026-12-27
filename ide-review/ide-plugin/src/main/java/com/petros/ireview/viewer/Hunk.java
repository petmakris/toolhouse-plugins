package com.petros.ireview.viewer;

/**
 * One changed range in git's form: 1-based starts and counts on the old and the new side. A side with no lines starts
 * after the line git names, as push.py's {@code hunks} writes it.
 */
public record Hunk(int leftStart, int leftCount, int rightStart, int rightCount) {

    public static Hunk of(int[] four) {
        return new Hunk(four[0], four[1], four[2], four[3]);
    }

    public int[] toArray() {
        return new int[]{leftStart, leftCount, rightStart, rightCount};
    }

    /** How far the new side is ahead of the old one after this range. */
    int offset() {
        return rightStart + rightCount - leftStart - leftCount;
    }
}
