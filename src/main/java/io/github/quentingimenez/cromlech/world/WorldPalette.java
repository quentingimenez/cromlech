/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Palette;
import io.github.quentingimenez.cromlech.core.Soil;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Clearable;
import net.minecraft.world.Container;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SideChainPart;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/** The blocks of the game. */
public record WorldPalette(ServerLevel level) implements Palette<Content>, Soil<Content> {
    private static final TagKey<Block> GROUND = TagKey.create(Registries.BLOCK, Cromlech.id("ground"));
    private static final TagKey<Block> WORKED_GROUND = TagKey.create(Registries.BLOCK, Cromlech.id("worked_ground"));
    private static final TagKey<Block> GIVES_WAY = TagKey.create(Registries.BLOCK, Cromlech.id("gives_way"));
    /** In each of these, one turns into another by itself, as soon as something covers it or not. */
    private static final List<Set<Block>> GROWING = List.of(Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.MYCELIUM),
            Set.of(Blocks.NETHERRACK, Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM));
    /** In each of these, one turns into another when it is used or walked on. */
    private static final List<Set<Block>> USED = List.of(
            Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.MYCELIUM, Blocks.FARMLAND, Blocks.DIRT_PATH),
            Set.of(Blocks.CAULDRON, Blocks.WATER_CAULDRON, Blocks.LAVA_CAULDRON, Blocks.POWDER_SNOW_CAULDRON));
    /** These numbers are no amounts: what somebody chose, or a signal. */
    private static final Set<Property<?>> SETTINGS = Set.of(BlockStateProperties.POWER,
            BlockStateProperties.ROTATION_16, BlockStateProperties.DELAY, BlockStateProperties.NOTE);
    /** And these are amounts, or something which can be taken out. */
    private static final Set<Property<?>> AMOUNTS = Set.of(BlockStateProperties.SLAB_TYPE,
            BlockStateProperties.WATERLOGGED, BlockStateProperties.BERRIES, BlockStateProperties.EYE);
    /** Swaps east and west, as a motion does. */
    private static final Mirror MIRROR = Mirror.FRONT_BACK;
    private static final String TYPE = "id";
    private static final String BEES = "bees";
    private static final String RECIPES = "RecipesUsed";
    private static final String PUSHED = "blockState";
    private static final String PUSHED_TO = "facing";
    private static final List<String> HIDDEN_ITEMS = List.of("LootTable", "LootTableSeed", "item");
    /** A lectern which shows a book it does not have takes no other one. */
    private static final List<BooleanProperty> SHOWN_ITEMS = List.of(BlockStateProperties.HAS_BOOK,
            BlockStateProperties.HAS_RECORD, BlockStateProperties.SLOT_0_OCCUPIED, BlockStateProperties.SLOT_1_OCCUPIED,
            BlockStateProperties.SLOT_2_OCCUPIED, BlockStateProperties.SLOT_3_OCCUPIED,
            BlockStateProperties.SLOT_4_OCCUPIED, BlockStateProperties.SLOT_5_OCCUPIED);

    /** What a crafter or a furnace does with what it holds: it would never stop if it comes back otherwise. */
    private static final List<BooleanProperty> SHOWN_WORK = List.of(BlockStateProperties.CRAFTING,
            BlockStateProperties.LIT);

    private static final List<Property<?>> SIGNALS = List.of(BlockStateProperties.POWERED, BlockStateProperties.POWER,
            BlockStateProperties.LIT, BlockStateProperties.EXTENDED, BlockStateProperties.TRIGGERED);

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
        return motion.isMirrored() ? MIRROR : Mirror.NONE;
    }

    @Override
    public Content turned(Content block, Motion motion) {
        return new Content(turned(block.state(), motion),
                isMoving(block) ? turnedOnItsWay(block.data(), motion) : block.data());
    }

    static BlockState turned(BlockState block, Motion motion) {
        BlockState state = motion.isMirrored() ? mirrored(block) : block;
        return withSides(state.rotate(rotation(motion)), block, motion);
    }

    /** What a piston is pushing just now: only this block tells what it is and where it goes. */
    private static boolean isMoving(Content block) {
        return block.state().is(Blocks.MOVING_PISTON) && block.data() != null;
    }

    private static CompoundTag turnedOnItsWay(CompoundTag data, Motion motion) {
        CompoundTag turned = data.copy();
        data.read(PUSHED, BlockState.CODEC)
                .ifPresent(pushed -> turned.store(PUSHED, BlockState.CODEC, turned(pushed, motion)));
        data.read(PUSHED_TO, Direction.LEGACY_ID_CODEC)
                .ifPresent(way -> turned.store(PUSHED_TO, Direction.LEGACY_ID_CODEC, turned(way, motion)));
        return turned;
    }

    public static Direction turned(Direction direction, Motion motion) {
        return rotation(motion).rotate(mirror(motion).mirror(direction));
    }

    /** The game does not turn the sides of a fire or of a chorus plant. */
    private static BlockState withSides(BlockState turned, BlockState state, Motion motion) {
        BlockState after = turned;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BooleanProperty property = PipeBlock.PROPERTY_BY_DIRECTION.get(side);
            if (!state.hasProperty(property))
                return turned;
            after = after.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(turned(side, motion)), state.getValue(property));
        }
        return after;
    }

    /** The game forgets that left and right swap: for the corners of stairs, large chests and rows of shelves. */
    private static BlockState mirrored(BlockState state) {
        if (state.hasProperty(BlockStateProperties.CHEST_TYPE))
            return state.mirror(MIRROR).setValue(BlockStateProperties.CHEST_TYPE,
                    state.getValue(BlockStateProperties.CHEST_TYPE).getOpposite());
        if (state.hasProperty(BlockStateProperties.SIDE_CHAIN_PART))
            return state.mirror(MIRROR).setValue(BlockStateProperties.SIDE_CHAIN_PART,
                    switch (state.getValue(BlockStateProperties.SIDE_CHAIN_PART)) {
                        case LEFT -> SideChainPart.RIGHT;
                        case RIGHT -> SideChainPart.LEFT;
                        case CENTER -> SideChainPart.CENTER;
                        case UNCONNECTED -> SideChainPart.UNCONNECTED;
                    });
        if (!state.hasProperty(BlockStateProperties.STAIRS_SHAPE)
                || !state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            return state.mirror(MIRROR);
        StairsShape swapped = switch (state.getValue(BlockStateProperties.STAIRS_SHAPE)) {
            case STRAIGHT -> StairsShape.STRAIGHT;
            case INNER_LEFT -> StairsShape.INNER_RIGHT;
            case INNER_RIGHT -> StairsShape.INNER_LEFT;
            case OUTER_LEFT -> StairsShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairsShape.OUTER_LEFT;
        };
        return state.setValue(BlockStateProperties.STAIRS_SHAPE, swapped).setValue(
                BlockStateProperties.HORIZONTAL_FACING,
                MIRROR.mirror(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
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

    /** Whether it works with what it holds, as a dropper does. */
    public boolean isContainer(Content block) {
        return block.createHolder(level, BlockPos.ZERO) instanceof Container;
    }

    /** What has a signal may be about to change: a repeater which covers another one has to be put all the same. */
    @Override
    public boolean canHold(Content block) {
        return block.data() != null || SIGNALS.stream().anyMatch(block.state()::hasProperty);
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
        // The experience a furnace gives with what it cooked
        if (!data.getCompoundOrEmpty(RECIPES).isEmpty())
            data.remove(RECIPES);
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
        return isSame(one.state().getBlock(), other.state().getBlock());
    }

    /** One turns into the other by itself. */
    public static boolean isSame(Block one, Block other) {
        return WeatheringCopper.getFirst(one) == WeatheringCopper.getFirst(other)
                || GROWING.stream().anyMatch(same -> same.contains(one) && same.contains(other));
    }

    @Override
    public boolean pushes(Content block) {
        return block.state().getBlock() instanceof PistonBaseBlock || block.state().is(Blocks.PISTON_HEAD)
                || block.state().is(Blocks.MOVING_PISTON);
    }

    @Override
    public Content pushed(Content block) {
        return !isMoving(block)
                ? block
                : block.data().read(PUSHED, BlockState.CODEC).map(state -> new Content(state, null)).orElse(block);
    }

    @Override
    public boolean isNatural(Content block) {
        return block.state().is(GROUND);
    }

    @Override
    public boolean isWorked(Content block) {
        return block.state().is(WORKED_GROUND);
    }

    @Override
    public boolean isOpen(Content block) {
        return block.state().canBeReplaced();
    }

    @Override
    public boolean givesWay(Content block) {
        return this.isOpen(block) || block.state().is(GIVES_WAY);
    }

    @Override
    public @Nullable Content liquid(Content block) {
        FluidState liquid = block.state().getFluidState();
        // A fence in the water is a wall: what is behind it may be dry
        return liquid.isSource() && block.state().getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()
                ? new Content(liquid.createLegacyBlock(), null)
                : null;
    }

    @Override
    public boolean holds(Content block) {
        return this.isNatural(block) || this.isWorked(block)
                || block.state().isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP)
                        && !block.state().is(BlockTags.LOGS);
    }

    @Override
    public boolean covers(Content block) {
        return !this.givesWay(block) && !block.state().is(BlockTags.LEAVES)
                && !block.state().getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    @Override
    public Content bare(Content block) {
        return new Content(block.state().trySetValue(BlockStateProperties.SNOWY, false), null);
    }

    @Override
    public boolean canTakeFrom(Content block, Content other) {
        Content one = this.pushed(block);
        Content now = this.pushed(other);
        return this.isSameBlock(one, now) || becomes(one.state().getBlock(), now.state().getBlock())
                || one.data() != null && this.holdsItems(now)
                        && one.data().getString(TYPE).equals(now.data().getString(TYPE));
    }

    /** What a player or the weather makes of a block, which is the same one still. */
    private static boolean becomes(Block one, Block other) {
        return USED.stream().anyMatch(same -> same.contains(one) && same.contains(other))
                || one instanceof FlowerPotBlock && other instanceof FlowerPotBlock
                || WeatheringCopper.getFirst(unwaxed(one)) == WeatheringCopper.getFirst(unwaxed(other));
    }

    private static Block unwaxed(Block block) {
        return HoneycombItem.WAX_OFF_BY_BLOCK.get().getOrDefault(block, block);
    }

    @Override
    public @Nullable Cell rest(Content block) {
        BlockState state = this.pushed(block).state();
        return state.is(Blocks.PISTON_HEAD)
                ? Content.cell(BlockPos.ZERO.relative(state.getValue(BlockStateProperties.FACING).getOpposite()))
                : null;
    }

    @Override
    public Content withDataOf(Content block, Content data) {
        Content now = this.pushed(data);
        // It goes on its way from where it was
        if (isMoving(block)) {
            CompoundTag onItsWay = block.data().copy();
            onItsWay.store(PUSHED, BlockState.CODEC, this.withDataOf(this.pushed(block), now).state());
            return new Content(block.state(), onItsWay);
        }
        // It holds its signal, which goes with the wires around it: they come back as they were
        if (block.state().is(Blocks.COMPARATOR))
            return block;
        BlockState state = asMany(block.state(), now.state());
        for (BooleanProperty shown : SHOWN_ITEMS)
            state = state.trySetValue(shown, now.state().getValueOrElse(shown, false));
        // A lamp or a torch comes back as it was: it has nothing which would tell it otherwise
        for (BooleanProperty shown : SHOWN_WORK)
            if (now.state().hasProperty(shown) && this.isContainer(now))
                state = state.trySetValue(shown, now.state().getValue(shown));
        return new Content(state, now.data());
    }

    /**
     * Turned as it was, and made of as much as there is now: with the old number of candles, or with two slabs for the
     * one which is left, some would come from nowhere.
     */
    private static BlockState asMany(BlockState before, BlockState now) {
        BlockState state = before.is(now.getBlock()) ? before : now.getBlock().withPropertiesOf(before);
        for (Property<?> property : now.getProperties())
            if (property instanceof IntegerProperty ? !SETTINGS.contains(property) : AMOUNTS.contains(property))
                state = with(state, property, now);
        // Its other half is gone
        if (now.getValueOrElse(BlockStateProperties.CHEST_TYPE, ChestType.LEFT) == ChestType.SINGLE)
            state = state.trySetValue(BlockStateProperties.CHEST_TYPE, ChestType.SINGLE);
        if (!(now.getBlock() instanceof VineBlock || now.getBlock() instanceof MultifaceBlock))
            return state;
        return withAsManySides(state, now);
    }

    /** One item for each side: those it had first, as nobody tells here which way the building turned. */
    private static BlockState withAsManySides(BlockState before, BlockState now) {
        List<BooleanProperty> sides = Stream.of(Direction.values()).map(PipeBlock.PROPERTY_BY_DIRECTION::get)
                .filter(before::hasProperty)
                .sorted(Comparator.comparing((BooleanProperty side) -> !(before.getValue(side) && now.getValue(side)))
                        .thenComparing(side -> !before.getValue(side)).thenComparing(side -> !now.getValue(side)))
                .toList();
        long left = sides.stream().filter(now::getValue).count();
        BlockState state = before;
        for (int i = 0; i < sides.size(); i++)
            state = state.setValue(sides.get(i), i < left);
        return state;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, BlockState now) {
        return state.trySetValue(property, now.getValue(property));
    }
}
