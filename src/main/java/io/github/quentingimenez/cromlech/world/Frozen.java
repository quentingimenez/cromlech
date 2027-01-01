/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Where a large change is read and written little by little: nothing may move there meanwhile, or an item would be lost
 * or there twice. Only for the thread of the server.
 */
public final class Frozen {
    /**
     * Nothing runs in the next chunks either: what pushes, flows or explodes from further away stops there. Their
     * blocks
     * may still change, or a piston from outside would lose what it pushes.
     */
    private static final int AROUND = 1;
    private static final int RADIUS_WITH_ENTITIES = 2;
    /** Well before the game forgets that they are wanted. */
    private static final int TICKS_BETWEEN_TICKETS = 100;
    // The game of a player who plays alone asks too, from its own thread
    private static final List<Frozen> ZONES = new CopyOnWriteArrayList<>();
    private static boolean isOurs = false;

    private final ServerLevel level;
    /** Those which are read or written. */
    private final Set<ChunkPos> wanted = new HashSet<>();
    private final LongOpenHashSet closed = new LongOpenHashSet();
    /** And those next to them. */
    private final LongOpenHashSet still = new LongOpenHashSet();
    /** The blocks which would have been told that one next to them changed. */
    private final Map<BlockPos, Block> untold = new LinkedHashMap<>();

    public Frozen(ServerLevel level) {
        this.level = level;
        ZONES.add(this);
    }

    /** From now on, nothing moves there. */
    public void add(ChunkPos chunk) {
        if (!wanted.add(chunk))
            return;
        closed.add(chunk.pack());
        this.keep(chunk);
        for (int x = -AROUND; x <= AROUND; x++)
            for (int z = -AROUND; z <= AROUND; z++)
                still.add(ChunkPos.pack(chunk.x() + x, chunk.z() + z));
        // Whoever has a chest open would still take from it
        for (ServerPlayer player : List.copyOf(level.players()))
            if (player.containerMenu != player.inventoryMenu && still.contains(player.chunkPosition().pack()))
                player.closeContainer();
    }

    private void keep(ChunkPos chunk) {
        level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, chunk, RADIUS_WITH_ENTITIES);
    }

    public void tick(int now) {
        if (now % TICKS_BETWEEN_TICKETS == 0)
            wanted.forEach(this::keep);
    }

    /** Everything goes on where it was. */
    public void melt() {
        ZONES.remove(this);
        untold.forEach((pos, changed) -> {
            if (level.isLoaded(pos))
                level.neighborChanged(pos, changed, null);
        });
        untold.clear();
    }

    public static boolean holds(Level level, long chunk) {
        // Asked many times at each tick: most of the time there is none
        if (ZONES.isEmpty())
            return false;
        for (Frozen zone : ZONES)
            if (zone.level == level && zone.still.contains(chunk))
                return true;
        return false;
    }

    public static boolean holds(Level level, BlockPos pos) {
        return !ZONES.isEmpty() && holds(level, ChunkPos.pack(pos));
    }

    /** Whether nobody may change anything there. */
    public static boolean refuses(Level level, BlockPos pos) {
        if (ZONES.isEmpty() || isOurs)
            return false;
        for (Frozen zone : ZONES)
            if (zone.level == level && zone.closed.contains(ChunkPos.pack(pos)))
                return true;
        return false;
    }

    /** Whether nothing may happen to it: what it holds is written down already. Players still walk there. */
    public static boolean refuses(Entity entity) {
        return !(entity instanceof Player) && refuses(entity.level(), entity.blockPosition());
    }

    /** Whether a block is only told at the end that one next to it changed: it could not do anything now. */
    public static boolean tellsLater(Level level, BlockPos pos, Block changed) {
        if (!refuses(level, pos))
            return false;
        for (Frozen zone : ZONES)
            if (zone.level == level && zone.closed.contains(ChunkPos.pack(pos)))
                zone.untold.put(pos.immutable(), changed);
        return true;
    }

    /** Only what is done here may change the blocks. */
    public static void write(Runnable work) {
        boolean wasOurs = isOurs;
        isOurs = true;
        try {
            work.run();
        } finally {
            isOurs = wasOurs;
        }
    }
}
