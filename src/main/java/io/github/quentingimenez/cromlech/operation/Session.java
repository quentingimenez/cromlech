/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.world.Content;
import org.jspecify.annotations.Nullable;

/** What a player is doing, forgotten when they leave. */
final class Session {
    static final int NOTHING_HELD = -1;

    PreviewMode mode = PreviewMode.BEFORE;
    /** Some of the project was too far to be read. */
    boolean isTooFar = false;
    int heldPoint = NOTHING_HELD;
    /** What they last saw of the project as it is. */
    @Nullable
    ChangeSet<Content> shown = null;
}
