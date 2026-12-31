/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import net.minecraft.world.level.ChunkPos;

/** Some of it is too far to be read. It may be tried again once this place is loaded. */
public final class NotLoaded extends Refusal {
    private static final long serialVersionUID = 1;

    private final transient ChunkPos chunk;

    public NotLoaded(ChunkPos chunk) {
        super("not_loaded");
        this.chunk = chunk;
    }

    public ChunkPos getChunk() {
        return chunk;
    }
}
