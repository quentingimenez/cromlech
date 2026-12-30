/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.preview.PreviewMode;

/** What a player is doing, forgotten when they leave. */
final class Session {
    static final int NOTHING_HELD = -1;

    PreviewMode mode = PreviewMode.BEFORE;
    boolean isShown = false;
    /** Some of the project was too far to be read. */
    boolean isTooFar = false;
    int heldPoint = NOTHING_HELD;
}
