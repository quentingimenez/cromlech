/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.world.ChangedLevel;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What to know before the world changes. The lists are what may be regretted, and have to be confirmed; the numbers are
 * only told.
 *
 * @param lost
 *            blocks which go away with the items they hold
 * @param loose
 *            blocks which would break or fall at the first change next to them, and did not before
 * @param changedSince
 *            to go back: where somebody built since
 * @param bound
 *            blocks which cannot be moved, for the mod they come from
 * @param creatures
 *            those which are in the way, and stay where they are
 */
public record Report(int added, int removed, int replaced, int decorations, int beds, int portals, int creatures,
        List<Cell> lost, List<Cell> loose, List<Cell> changedSince, List<Cell> bound) {
    private static final TagKey<Block> BOUND_TO_PLACE = TagKey.create(Registries.BLOCK, Cromlech.id("bound_to_place"));

    static Report of(ServerLevel level, ChangeSet<Content> changes, List<Decoration> decorations, Set<Entity> moved,
            List<Cell> changedSince) {
        WorldPalette palette = new WorldPalette(level);
        int beds = 0;
        int portals = 0;
        List<Cell> bound = new ArrayList<>();
        Set<Cell> filled = new HashSet<>();
        for (var entry : changes.changes().entrySet()) {
            BlockState before = entry.getValue().before().state();
            if (before.is(BlockTags.BEDS))
                beds++;
            if (before.is(BlockTags.PORTALS))
                portals++;
            if (before.is(BOUND_TO_PLACE) || entry.getValue().after().state().is(BOUND_TO_PLACE))
                bound.add(entry.getKey());
            if (!palette.isAir(entry.getValue().after()))
                filled.add(entry.getKey());
        }
        List<Cell> loose = loose(level, changes);
        List<Cell> lost = new ArrayList<>(changes.lost(palette));
        decorations.forEach(decoration -> decoration.lost(level).ifPresent(lost::add));
        int going = (int) decorations.stream().filter(decoration -> decoration.arrives(level)).count();
        int creatures = 0;
        for (Entity entity : inside(level, filled)) {
            if (moved.contains(entity) || entity instanceof Player)
                continue;
            // The game breaks it as soon as it finds a block there
            if (entity instanceof HangingEntity)
                loose.add(Content.cell(entity.blockPosition()));
            else if (entity instanceof LivingEntity)
                creatures++;
        }
        return new Report(changes.count(ChangeSet.Kind.ADDED, palette), changes.count(ChangeSet.Kind.REMOVED, palette),
                changes.count(ChangeSet.Kind.REPLACED, palette), going, beds, portals, creatures, List.copyOf(lost),
                List.copyOf(loose), changedSince, List.copyOf(bound));
    }

    private static List<Entity> inside(ServerLevel level, Set<Cell> filled) {
        if (filled.isEmpty())
            return List.of();
        return level.getEntities((Entity) null, Content.box(filled),
                entity -> BlockPos.betweenClosedStream(entity.getBoundingBox().deflate(0.01))
                        .anyMatch(pos -> filled.contains(Content.cell(pos))));
    }

    private static List<Cell> loose(ServerLevel level, ChangeSet<Content> changes) {
        ChangedLevel after = new ChangedLevel(level, changes);
        Set<Cell> touched = new HashSet<>();
        for (Cell cell : changes.changes().keySet()) {
            touched.add(cell);
            for (Direction side : Direction.values())
                touched.add(Content.cell(Content.pos(cell).relative(side)));
        }
        List<Cell> loose = new ArrayList<>();
        for (Cell cell : touched) {
            BlockPos pos = Content.pos(cell);
            BlockState state = after.getBlockState(pos);
            if (state.isAir() || !ChangedLevel.isLoose(after, pos, state))
                continue;
            ChangeSet.Change<Content> change = changes.changes().get(cell);
            BlockPos from = change == null || change.from() == null ? pos : Content.pos(change.from());
            BlockState there = level.getBlockState(from);
            // Some builders hang things in the air on purpose
            if (!there.is(state.getBlock()) || !ChangedLevel.isLoose(level, from, there))
                loose.add(cell);
        }
        return loose;
    }

    public boolean mustBeConfirmed() {
        return !lost.isEmpty() || !loose.isEmpty() || !changedSince.isEmpty();
    }

    /** The same things to regret. */
    boolean warnsLike(Report other) {
        return Set.copyOf(lost).equals(Set.copyOf(other.lost)) && Set.copyOf(loose).equals(Set.copyOf(other.loose))
                && Set.copyOf(changedSince).equals(Set.copyOf(other.changedSince));
    }
}
