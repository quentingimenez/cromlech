/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.Limits;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Study;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Frozen;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A change which is too large for one tick. Nothing moves in its place from the moment it is read until its last block
 * is written: it is worked out and saved beside the server, then written a little at each tick.
 */
final class Job {
    /** What the player wants to know or to do. */
    enum Goal {
        LOOK,
        /** They are asked first when there is something to regret. */
        CARRY_OUT,
        /** Nobody is inside any more: only if it is still what was told. */
        CARRY_OUT_AFTER_WAITING
    }

    private record Studied(Checked checked, boolean isAsTold, boolean isAsShown) {
    }

    private static final long NANOS_TO_COPY = 5_000_000;
    private static final int TICKS_BETWEEN_NEWS = 10;
    private static final int HUNDRED = 100;

    private final Works works;
    private final MinecraftServer server;
    private final UUID player;
    private final Request request;
    private final Goal goal;
    private final @Nullable Order told;
    private final @Nullable ChangeSet<Content> shown;
    /** Where the others were before they came inside. */
    private final Map<UUID, Vec3> outside = new HashMap<>();
    @Nullable
    Frozen frozen = null;
    /** At each tick. */
    long nanosToWrite = 15_000_000;
    private @Nullable Study<Studied> study = null;
    @Nullable
    Works.Numbered numbered = null;
    private @Nullable CompletableFuture<Void> saving = null;
    @Nullable
    Writing writing = null;
    private boolean isOver = false;

    /**
     * @param told
     *            what the player agreed with
     * @param shown
     *            what they see
     */
    Job(Works works, MinecraftServer server, UUID player, Request request, Goal goal, @Nullable Order told,
            @Nullable ChangeSet<Content> shown) {
        this.works = works;
        this.server = server;
        this.player = player;
        this.request = request;
        this.goal = goal;
        this.told = told;
        this.shown = shown;
    }

    boolean isOf(UUID one) {
        return player.equals(one);
    }

    /** Whether it cannot be given up any more. */
    boolean isSavedOrWritten() {
        return saving != null;
    }

    /** Whether the world is not as it was, nor as it will be. */
    boolean isWriting() {
        return writing != null;
    }

    private @Nullable ServerPlayer player() {
        return server.getPlayerList().getPlayer(player);
    }

    // --- Each tick

    /** Goes on, when it is its turn. Whether it is over. */
    boolean tick() {
        int now = server.getTickCount();
        if (frozen != null)
            frozen.tick(now);
        if (writing != null)
            this.write(writing, System.nanoTime() + nanosToWrite);
        else if (saving != null)
            this.startToWrite(saving);
        else
            this.study(now);
        if (!isOver && now % TICKS_BETWEEN_NEWS == 0)
            this.tellNews();
        return isOver;
    }

    private void tellNews() {
        ServerPlayer asking = this.player();
        if (asking != null)
            asking.sendOverlayMessage(writing != null
                    ? Component.translatable("cromlech.work.writing", (int) (writing.progress() * HUNDRED))
                    : Component.translatable(saving != null ? "cromlech.work.saving" : "cromlech.work.looking"));
    }

    /** Another one goes first. */
    void tellItWaits() {
        ServerPlayer asking = this.player();
        if (asking != null && server.getTickCount() % TICKS_BETWEEN_NEWS == 0)
            asking.sendOverlayMessage(Component.translatable("cromlech.work.queued"));
    }

    private void end() {
        if (frozen != null)
            frozen.melt();
        isOver = true;
    }

    private void refuse(Refusal refusal) {
        ServerPlayer asking = this.player();
        if (asking != null)
            asking.sendSystemMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
        this.end();
    }

    // --- To work it out

    private void study(int now) {
        if (study == null) {
            // Another one came first
            if (!works.isStillAsked(request)) {
                this.refuse(new Refusal("changed_while_waiting"));
                return;
            }
            Frozen zone = goal == Goal.LOOK ? null : new Frozen(request.level());
            frozen = zone;
            study = new Study<>(Study.WORKS, request.level(), now, chunk -> {
                if (zone != null)
                    zone.add(chunk);
            }, this::study, this::decide, this::refuse);
        }
        study.tick(now, System.nanoTime() + NANOS_TO_COPY);
    }

    private Studied study(Scene scene) throws Refusal {
        Order order = new Preparation(scene, works.history(), server.registryAccess(), Long.MAX_VALUE).prepare(request,
                Limits.current().largestSelection());
        return new Studied(Checked.of(order, scene), told != null && order.isAsTold(told),
                shown == null || shown.isLike(order.changes(), new WorldPalette(request.level()), false));
    }

    private void decide(Studied studied) {
        ServerPlayer asking = this.player();
        if (asking == null) {
            this.end();
            return;
        }
        Checked checked = studied.checked();
        if (goal == Goal.LOOK) {
            this.end();
            works.tellReport(asking, checked);
            return;
        }
        try {
            checked.orRefuse();
            if (!works.isStillAsked(request))
                throw new Refusal("changed_while_waiting");
            works.checkMayApply(asking);
            works.checkMay(asking, request.project(), request.entry());
            Works.checkMayCopy(asking, request);
            if (goal == Goal.CARRY_OUT_AFTER_WAITING && !studied.isAsTold())
                throw new Refusal("changed_while_waiting");
            if (!studied.isAsShown())
                works.showAgain(asking, checked.order().changes());
            if (works.mayStart(asking, checked.order(), studied.isAsTold()))
                this.save(asking, checked.order());
            else {
                this.end();
                works.tellWhy(asking, checked.order());
            }
        } catch (Refusal refusal) {
            this.refuse(refusal);
        }
    }

    // --- To write it

    private void save(ServerPlayer asking, Order order) {
        Works.Numbered next = works.number(asking, order);
        // Its number is taken from now on
        works.history().put(next.saved().entry());
        numbered = next;
        // Not where changes are worked out: this may wait for the server, which waits for the file when it stops
        saving = CompletableFuture.runAsync(() -> {
            try {
                works.history().writeFile(next.saved());
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }, Util.ioPool());
    }

    private void startToWrite(CompletableFuture<Void> written) {
        this.keepOut(numbered.order());
        if (!written.isDone())
            return;
        try {
            written.join();
            writing = numbered.writing();
        } catch (CompletionException failure) {
            this.refuse(works.cannotSave(numbered, failure));
        }
    }

    private void write(Writing blocks, long deadline) {
        this.keepOut(numbered.order());
        try {
            if (!blocks.advance(deadline))
                return;
        } catch (RuntimeException failure) {
            this.refuse(works.putBack(numbered, blocks, failure));
            return;
        }
        this.end();
        works.settle(numbered);
        ServerPlayer asking = this.player();
        if (asking != null)
            works.tellDone(asking, numbered.order());
    }

    /** Nobody was inside when it started: whoever comes meanwhile goes back where they were, or on top. */
    private void keepOut(Order order) {
        for (ServerPlayer one : List.copyOf(order.level().players())) {
            if (one.isSpectator())
                continue;
            if (!Report.isIn(one, order.space())) {
                outside.put(one.getUUID(), one.position());
                continue;
            }
            Vec3 known = outside.get(one.getUUID());
            Vec3 back = known == null ? above(one, Report.box(order.space()).maxY) : known;
            one.stopRiding();
            one.teleportTo(back.x, back.y, back.z);
            one.resetFallDistance();
            one.sendOverlayMessage(Component.translatable("cromlech.work.still").withStyle(ChatFormatting.GOLD));
        }
    }

    /** The first place with room for a player: right on top of a cellar, there is the ground. */
    private static Vec3 above(ServerPlayer player, double top) {
        double y = top;
        while (y <= player.level().getMaxY()
                && !player.level().noCollision(player, player.getBoundingBox().move(0, y - player.getY(), 0)))
            y++;
        return new Vec3(player.getX(), y, player.getZ());
    }

    // --- To stop

    /** Whether nothing was written yet: it is given up. */
    boolean cancel() {
        if (this.isSavedOrWritten())
            return false;
        if (study != null)
            study.cancel();
        this.end();
        return true;
    }

    /** The server stops: what was started is finished at once. */
    void finish() {
        if (this.cancel())
            return;
        while (!isOver)
            if (writing != null)
                this.write(writing, System.nanoTime() + Writing.FOREVER);
            else {
                saving.exceptionally(failure -> null).join();
                this.startToWrite(saving);
            }
        Cromlech.LOGGER.info("The change of {} was finished before the server stopped", request.project().name());
    }
}
