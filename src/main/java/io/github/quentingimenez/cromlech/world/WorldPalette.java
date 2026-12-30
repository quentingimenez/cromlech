/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Palette;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;

/** The blocks of the game. */
public record WorldPalette(ServerLevel level) implements Palette<Content> {
    private static final String BEES = "bees";

    @Override
    public Content air() {
        return Content.AIR;
    }

    @Override
    public boolean isAir(Content block) {
        return block.state().isAir();
    }

    public static Rotation rotation(Motion motion) {
        return switch (motion.turns()) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    public static Mirror mirror(Motion motion) {
        return motion.isMirrored() ? Mirror.FRONT_BACK : Mirror.NONE;
    }

    @Override
    public Content turned(Content block, Motion motion) {
        return new Content(block.state().mirror(mirror(motion)).rotate(rotation(motion)), block.data());
    }

    @Override
    public boolean matches(Content one, Content other) {
        return one.state() == other.state();
    }

    /** A sign keeps its text and a banner its drawing: only what would exist twice goes away. */
    @Override
    public Content emptied(Content block) {
        BlockEntity holder = block.createHolder(level, BlockPos.ZERO);
        if (holder == null)
            return block;
        if (holder instanceof Clearable container)
            container.clearContent();
        CompoundTag data = Content.save(holder, level);
        data.remove(BEES);
        return new Content(block.state(), data);
    }

    @Override
    public boolean isSameBlock(Content one, Content other) {
        return one.state().is(other.state().getBlock());
    }

    @Override
    public Content withDataOf(Content block, Content data) {
        return new Content(block.state(), data.data());
    }
}
