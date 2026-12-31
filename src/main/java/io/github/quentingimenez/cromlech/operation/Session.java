/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.world.Content;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/** What a player is doing, forgotten when they leave. */
final class Session {
    static final int NOTHING_HELD = -1;

    PreviewMode mode = PreviewMode.BEFORE;
    /** A place of the project which was too far to be read. */
    @Nullable
    ChunkPos missing = null;
    int heldPoint = NOTHING_HELD;
    /** What they last saw of the project as it is. */
    @Nullable
    ChangeSet<Content> shown = null;
    /** The outlines they last saw. */
    @Nullable
    Sketch sketch = null;
    /** What they will see once it is worked out. */
    @Nullable
    Study<?> study = null;

    void stopStudy() {
        if (study != null)
            study.cancel();
        study = null;
    }
}
