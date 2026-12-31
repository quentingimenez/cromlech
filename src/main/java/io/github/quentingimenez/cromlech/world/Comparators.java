/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** They read chests, and are told when one changes. Told too early, before their floor is there, they fall down. */
public final class Comparators {
    private Comparators() {
    }

    /** Once every block is there. */
    public static void tell(ServerLevel level, ChangeSet<Content> changes) {
        changes.changes().forEach((cell, change) -> {
            if (!change.before().state().hasAnalogOutputSignal() && !change.after().state().hasAnalogOutputSignal())
                return;
            tellAround(level, Content.pos(cell), change.after().state().getBlock());
        });
    }

    /** Those which read this place, also through a block. */
    static void tellAround(ServerLevel level, BlockPos pos, Block changed) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(side);
            if (level.isLoaded(next) && level.getBlockState(next).isRedstoneConductor(level, next))
                next = next.relative(side);
            if (level.isLoaded(next))
                tell(level, next, changed);
        }
    }

    private static void tell(ServerLevel level, BlockPos pos, Block changed) {
        BlockState state = level.getBlockState(pos);
        // One without a floor stays, like all that is put down as it was
        if (state.is(Blocks.COMPARATOR) && state.canSurvive(level, pos))
            level.neighborChanged(state, pos, changed, null, false);
    }
}
