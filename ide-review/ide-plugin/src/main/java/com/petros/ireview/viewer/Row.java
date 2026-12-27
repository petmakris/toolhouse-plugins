package com.petros.ireview.viewer;

/**
 * One row of a diff: a line of each side, or 0 for no line on that side. {@code fold} is the index of the first row of
 * the block of imports this row belongs to, or -1.
 */
public final class Row {
    public enum Type { SAME, MOD, DEL, ADD }

    public final int left;
    public final int right;
    public final Type type;
    int fold = -1;
    /** A changed blank row at an end of a block of imports: shown, but no change. */
    boolean quiet;

    public Row(int left, int right, Type type) {
        this.left = left;
        this.right = right;
        this.type = type;
    }

    public int fold() {
        return fold;
    }

    public boolean inImports() {
        return fold >= 0;
    }

    /** A change the reader is shown: imports are managed by the editor, so a change of theirs is none. */
    public boolean isChange() {
        return type != Type.SAME && fold < 0 && !quiet;
    }

    public boolean quiet() {
        return quiet;
    }

    public int line(Side side) {
        return side == Side.LEFT ? left : right;
    }

    @Override public String toString() {
        return "[" + left + "," + right + "," + type + (fold >= 0 ? ",fold " + fold : "") + "]";
    }
}
