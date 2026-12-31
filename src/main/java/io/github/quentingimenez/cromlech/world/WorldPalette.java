/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Palette;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** The blocks of the game. */
public record WorldPalette(ServerLevel level) implements Palette<Content> {
    private static final String BEES = "bees";
    private static final List<String> HIDDEN_ITEMS = List.of("LootTable", "LootTableSeed", "item");
    /** A lectern which shows a book it does not have takes no other one. */
    private static final List<BooleanProperty> SHOWN_ITEMS = List.of(BlockStateProperties.HAS_BOOK,
            BlockStateProperties.HAS_RECORD, BlockStateProperties.SLOT_0_OCCUPIED, BlockStateProperties.SLOT_1_OCCUPIED,
            BlockStateProperties.SLOT_2_OCCUPIED, BlockStateProperties.SLOT_3_OCCUPIED,
            BlockStateProperties.SLOT_4_OCCUPIED, BlockStateProperties.SLOT_5_OCCUPIED);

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

    /** Also a chest nobody opened yet, which only knows what it will hold. */
    @Override
    public boolean holdsItems(Content block) {
        return block.data() != null && !this.emptied(block).equals(block);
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
        if (!data.getListOrEmpty(BEES).isEmpty())
            data.remove(BEES);
        // What a chest nobody opened yet will hold, or suspicious sand
        for (String key : HIDDEN_ITEMS)
            data.remove(key);
        BlockState state = block.state();
        for (BooleanProperty shown : SHOWN_ITEMS)
            state = state.trySetValue(shown, false);
        return new Content(state, data);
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
