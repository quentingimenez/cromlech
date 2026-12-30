/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.function.IntPredicate;

/** Finds how high a building is, for a selection drawn on the ground. */
public final class Layers {
    private Layers() {
    }

    /** The last layer before an empty one, above the highest chosen block. */
    public static int top(int from, int highest, IntPredicate isFilled) {
        int top = from;
        while (top < highest && isFilled.test(top + 1))
            top++;
        return top;
    }
}
