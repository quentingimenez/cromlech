/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Halo;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Outline;
import io.github.quentingimenez.cromlech.core.Segment;
import io.github.quentingimenez.cromlech.operation.Sketch;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.PlayerSettings;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** What each player sees of the projects, which nobody else sees. */
public final class Previews {
    // Read by every thread which sends a packet
    private static final Map<UUID, Cover> COVERS = new ConcurrentHashMap<>();
    private static final Map<UUID, Drawing> DRAWINGS = new HashMap<>();
    /** The sections which are not shown yet, the nearest first, with all the covers the player may see there. */
    private static final Map<UUID, Map<SectionPos, List<Cover>>> LATE = new HashMap<>();
    /** A small preview is shown at once, however late the server is. */
    private static final int FEWEST_SECTIONS_AT_ONCE = 6;
    /** A large one comes little by little: neither the server nor the game of the player waits for it. */
    static long nanosToShow = 8_000_000;
    /** The blocks a player tried to break and may not. */
    private static final Map<UUID, Set<BlockPos>> REFUSED = new HashMap<>();
    // Our own packets are already right
    private static final ThreadLocal<Boolean> IS_OURS = ThreadLocal.withInitial(() -> false);

    private Previews() {
    }

    /**
     * Draws a project for a player, in place of what they saw before.
     *
     * @param sketch
     *            nothing when only the points are known
     * @param cover
     *            nothing to leave the blocks as they see them
     */
    public static void show(ServerPlayer player, Project project, @Nullable Sketch sketch, @Nullable Cover cover,
            PreviewMode mode, PlayerSettings settings, int heldPoint) {
        if (cover != null)
            cover(player, cover);
        removeDrawing(player);
        if (project.points().isEmpty())
            return;
        Drawing drawing = new Drawing(project.points().getFirst());
        for (int i = 0; i < project.points().size(); i++)
            drawing.addPoint(project.points().get(i), i + 1, i == heldPoint);
        if (sketch != null) {
            // The other views show it with the blocks themselves
            if (mode == PreviewMode.BEFORE) {
                addHalo(drawing, player.level(), project.removed(), settings.before().color());
                addHalo(drawing, player.level(), project.added(), DyeColor.LIME);
            }
            addOutline(drawing, sketch.before(), settings.before(), Drawing.THIN);
            if (!project.motion().equals(Motion.NONE))
                addOutline(drawing, sketch.after(), settings.after(), Drawing.THICK);
        }
        drawing.show(player);
        DRAWINGS.put(player.getUUID(), drawing);
    }

    private static void addHalo(Drawing drawing, ServerLevel level, List<BlockPos> blocks, DyeColor color) {
        drawing.addHalo(blocks.stream().map(Content::cell).collect(Collectors.toSet()), new Halo.World() {
            @Override
            public boolean isOpaque(Cell cell) {
                BlockPos pos = Content.pos(cell);
                return level.isLoaded(pos) && level.getBlockState(pos).isSolidRender();
            }

            @Override
            public boolean isFull(Cell cell) {
                BlockPos pos = Content.pos(cell);
                return level.isLoaded(pos) && Block.isShapeFullBlock(level.getBlockState(pos).getShape(level, pos));
            }
        }, Paint.of(color));
    }

    private static void addOutline(Drawing drawing, List<Segment> lines, OutlineStyle style, float thickness) {
        if (style.isShown())
            drawing.addLines(lines.size() > Drawing.MOST_LINES ? box(lines) : lines, style.color(), thickness);
    }

    private static List<Segment> box(List<Segment> lines) {
        int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] high = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        lines.stream().flatMap(line -> Stream.of(line.from(), line.to())).forEach(corner -> {
            int[] place = {corner.x(), corner.y(), corner.z()};
            for (int axis = 0; axis < 3; axis++) {
                low[axis] = Math.min(low[axis], place[axis]);
                high[axis] = Math.max(high[axis], place[axis]);
            }
        });
        return Outline.box(new Cell(low[0], low[1], low[2]), new Cell(high[0], high[1], high[2]));
    }

    /** Gives the world back. */
    public static void clear(ServerPlayer player) {
        cover(player, Cover.none(player.level()));
        removeDrawing(player);
    }

    /** The player is gone, or has a new world: there is nothing to send. */
    public static void forget(ServerPlayer player) {
        COVERS.remove(player.getUUID());
        LATE.remove(player.getUUID());
        REFUSED.remove(player.getUUID());
        removeDrawing(player);
    }

    private static void removeDrawing(ServerPlayer player) {
        Drawing old = DRAWINGS.remove(player.getUUID());
        if (old != null)
            old.remove();
    }

    private static void cover(ServerPlayer player, Cover cover) {
        Cover known = cover.isEmpty() ? COVERS.remove(player.getUUID()) : COVERS.put(player.getUUID(), cover);
        Cover old = known == null ? Cover.none(player.level()) : known;
        Map<SectionPos, List<Cover>> late = LATE.getOrDefault(player.getUUID(), Map.of());
        BlockPos middle = player.blockPosition();
        Map<SectionPos, List<Cover>> next = new LinkedHashMap<>();
        Stream.of(old.sections(), cover.sections(), late.keySet().stream()).flatMap(sections -> sections).distinct()
                .sorted(Comparator.comparingDouble(section -> section.center().distSqr(middle)))
                .forEach(section -> next.put(section,
                        Stream.concat(late.getOrDefault(section, List.of()).stream(), Stream.of(old)).toList()));
        LATE.put(player.getUUID(), next);
        showLate(player, System.nanoTime() + nanosToShow);
    }

    /** Goes on with what is not shown yet. */
    public static void tick(MinecraftServer server) {
        long deadline = System.nanoTime() + nanosToShow;
        for (UUID id : List.copyOf(LATE.keySet()))
            if (server.getPlayerList().getPlayer(id) instanceof ServerPlayer player)
                showLate(player, deadline);
            else
                LATE.remove(id);
    }

    private static void showLate(ServerPlayer player, long deadline) {
        Map<SectionPos, List<Cover>> late = LATE.get(player.getUUID());
        Cover known = COVERS.get(player.getUUID());
        Cover cover = known == null ? Cover.none(player.level()) : known;
        IS_OURS.set(true);
        try {
            Iterator<Map.Entry<SectionPos, List<Cover>>> next = late.entrySet().iterator();
            for (int count = 0; next.hasNext()
                    && (count < FEWEST_SECTIONS_AT_ONCE || System.nanoTime() - deadline < 0); count++) {
                Map.Entry<SectionPos, List<Cover>> section = next.next();
                cover.show(section.getKey(), section.getValue(), player.connection::send);
                next.remove();
            }
        } finally {
            IS_OURS.set(false);
        }
        if (late.isEmpty())
            LATE.remove(player.getUUID());
    }

    /** Whether the player sees another block than the real one. */
    public static boolean hides(ServerPlayer player, BlockPos pos) {
        Cover cover = COVERS.get(player.getUUID());
        return cover != null && cover.hides(pos);
    }

    /** Whether there is such a block where the player looks, up to the first real one. */
    public static boolean hidesInFrontOf(ServerPlayer player) {
        Cover cover = COVERS.get(player.getUUID());
        if (cover == null)
            return false;
        Vec3 eyes = player.getEyePosition();
        Vec3 end = eyes.add(player.getLookAngle().scale(player.blockInteractionRange()));
        BlockHitResult hit = player.level()
                .clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return BlockGetter.traverseBlocks(eyes, hit.getLocation(), cover,
                (blocks, pos) -> blocks.hides(pos) ? true : null, blocks -> false);
    }

    /**
     * The player hit a block which stays there. In creative mode, their game already broke it, and puts a new one back
     * once the server answers: a sign would be blank.
     */
    public static void refuseToBreak(ServerPlayer player, BlockPos pos) {
        REFUSED.computeIfAbsent(player.getUUID(), id -> new HashSet<>()).add(pos.immutable());
    }

    private static void fillAgain(ServerPlayer player, @Nullable Cover cover, Consumer<Packet<?>> out) {
        Set<BlockPos> refused = REFUSED.remove(player.getUUID());
        if (refused == null)
            return;
        ServerLevel level = player.level();
        for (BlockPos pos : refused) {
            if (!level.isLoaded(pos))
                continue;
            Content content = cover != null && cover.hides(pos)
                    ? cover.get(pos.getX(), pos.getY(), pos.getZ())
                    : Content.read(level, pos);
            BlockEntity holder = content.createHolder(level, pos);
            if (holder != null)
                out.accept(ClientboundBlockEntityDataPacket.create(holder));
        }
    }

    /** Whether some of it still has to be sent. */
    public static boolean isLate(ServerPlayer player) {
        return LATE.containsKey(player.getUUID());
    }

    public static boolean isCovered(ServerPlayer player) {
        return COVERS.containsKey(player.getUUID());
    }

    /** Every packet to a player goes through here. */
    public static void filter(ServerPlayer player, Packet<?> packet, Consumer<Packet<?>> out) {
        Cover cover = COVERS.get(player.getUUID());
        if (cover == null || IS_OURS.get())
            out.accept(packet);
        else
            cover.filter(packet, out);
        // The answer to the clicks, which only the thread of the server sends
        if (packet instanceof ClientboundBlockChangedAckPacket)
            fillAgain(player, cover, out);
    }

    /** How many lines, stones and numbers a player sees. */
    public static int countDrawn(ServerPlayer player) {
        Drawing drawing = DRAWINGS.get(player.getUUID());
        return drawing == null ? 0 : drawing.size();
    }
}
