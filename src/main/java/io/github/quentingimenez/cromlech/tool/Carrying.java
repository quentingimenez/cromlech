/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.tool;

import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.project.Project;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

/**
 * What a player took with the wand, and pushes with the wheel. The server is only told about the wheel when it changes
 * the slot in the hand: meanwhile, the hotbar of the player shows a wand everywhere and the real slot stays the same.
 * It is over as soon as anything else changes the project or the view.
 */
public final class Carrying {
    private static final Map<UUID, Carrying> ALL = new HashMap<>();
    /** Whose game may still believe in the wands it was shown, and the ping it answers once it does not. */
    private static final Map<UUID, Integer> CATCHING_UP = new HashMap<>();
    private static final int TICKS_BETWEEN_STEPS = 2;
    private static final int TICKS_BETWEEN_REMINDERS = 40;
    private static final int MILLISECONDS_IN_A_TICK = 50;
    /** The server keeps most of its time for the others, even with the largest building. */
    private static final int REST = 4;
    /** Pings of other mods hardly have the same numbers. */
    private static int lastPing = 0x43524F4D;

    private final Project before;
    /** The slot in the game of the player. */
    private int slot;
    private BlockPos waiting = BlockPos.ZERO;
    private int nextStep = 0;
    private int nextReminder = 0;

    private Carrying(Project before, int slot) {
        this.before = before;
        this.slot = slot;
    }

    private static @Nullable Carrying of(ServerPlayer player) {
        return ALL.get(player.getUUID());
    }

    public static boolean isCarrying(ServerPlayer player) {
        return ALL.containsKey(player.getUUID());
    }

    /** Takes what the player sees: the building after, the frame before. */
    static Component take(ServerPlayer player) throws Refusal {
        Workshop workshop = Workshop.of(player.level().getServer());
        Project project = workshop.checkMovable(player);
        ALL.put(player.getUUID(), new Carrying(project, player.getInventory().getSelectedSlot()));
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++)
            player.connection.send(new ClientboundSetPlayerInventoryPacket(slot, player.getMainHandItem().copy()));
        return help(workshop, player);
    }

    private static Component help(Workshop workshop, ServerPlayer player) {
        return Component.translatable(workshop.mode(player.getUUID()) == PreviewMode.BEFORE
                ? "cromlech.carry.frame"
                : "cromlech.carry.building");
    }

    static Component put(ServerPlayer player) throws Refusal {
        Carrying carrying = of(player);
        // The last turns of the wheel, not applied yet
        try {
            carrying.step(player);
        } finally {
            stop(player);
        }
        return Component.translatable("cromlech.carry.put");
    }

    static Component putBack(ServerPlayer player) throws Refusal {
        Project before = of(player).before;
        stop(player);
        Workshop.of(player.level().getServer()).putBack(player, before);
        return Component.translatable("cromlech.carry.back");
    }

    /** Gives the hotbar back. */
    static void stop(ServerPlayer player) {
        if (ALL.remove(player.getUUID()) == null)
            return;
        player.inventoryMenu.sendAllDataToRemote();
        player.connection.send(new ClientboundSetHeldSlotPacket(player.getInventory().getSelectedSlot()));
        CATCHING_UP.put(player.getUUID(), ++lastPing);
        player.connection.send(new ClientboundPingPacket(lastPing));
    }

    /** What the player pushes, or how they see it, was changed by something else than the wheel. */
    public static void letGo(ServerPlayer player) {
        if (!isCarrying(player))
            return;
        stop(player);
        player.sendOverlayMessage(Component.translatable("cromlech.carry.ended").withStyle(ChatFormatting.YELLOW));
    }

    static void forget(ServerPlayer player) {
        ALL.remove(player.getUUID());
        CATCHING_UP.remove(player.getUUID());
    }

    /** The slot changed in the game of the player. Gives whether it was for the wand. */
    public static boolean onSlot(ServerPlayer player, int slot) {
        Carrying carrying = of(player);
        if (carrying == null)
            return false;
        int slots = Inventory.getSelectionSize();
        // The hotbar is a circle. Turning the wheel up, away from the player, goes to the slot before
        int steps = Math.floorMod(carrying.slot - slot + slots / 2, slots) - slots / 2;
        carrying.slot = slot;
        // Not the direction of the head, which follows one tick later
        Direction direction = Direction.getApproximateNearest(player.getLookAngle());
        carrying.waiting = carrying.waiting.relative(direction, steps);
        return true;
    }

    /**
     * In creative mode, the game of the player decides what the slots hold, but it does not have the real ones, until
     * it read those it was sent. Gives whether to refuse what it says.
     */
    public static boolean onCreativeSlot(ServerPlayer player) {
        letGo(player);
        return CATCHING_UP.containsKey(player.getUUID());
    }

    /** The game of the player read everything which was sent before this ping. */
    public static void onPong(ServerPlayer player, int ping) {
        CATCHING_UP.remove(player.getUUID(), ping);
    }

    public static void tick(ServerPlayer player) {
        Carrying carrying = of(player);
        if (carrying == null)
            return;
        if (!Wand.isHeldBy(player)) {
            letGo(player);
            return;
        }
        int now = player.level().getServer().getTickCount();
        if (!carrying.waiting.equals(BlockPos.ZERO) && now >= carrying.nextStep) {
            long start = System.nanoTime();
            Wand.tell(player, () -> carrying.step(player));
            long milliseconds = (System.nanoTime() - start) / 1_000_000;
            carrying.nextStep = now
                    + Math.max(TICKS_BETWEEN_STEPS, (int) (milliseconds * REST / MILLISECONDS_IN_A_TICK));
            carrying.nextReminder = now + TICKS_BETWEEN_REMINDERS;
        } else if (now >= carrying.nextReminder) {
            player.sendOverlayMessage(
                    help(Workshop.of(player.level().getServer()), player).copy().withStyle(ChatFormatting.YELLOW));
            carrying.nextReminder = now + TICKS_BETWEEN_REMINDERS;
        }
    }

    private Component step(ServerPlayer player) throws Refusal {
        BlockPos by = waiting;
        waiting = BlockPos.ZERO;
        Workshop workshop = Workshop.of(player.level().getServer());
        Project project = workshop.push(player, by);
        if (workshop.mode(player.getUUID()) != PreviewMode.BEFORE)
            return Component.translatable(project.isCopy() ? "cromlech.motion.copied" : "cromlech.motion.moved",
                    project.motion().shift().x(), project.motion().shift().y(), project.motion().shift().z());
        BlockPos total = project.points().getFirst().subtract(before.points().getFirst());
        return Component.translatable("cromlech.frame.moved", total.getX(), total.getY(), total.getZ());
    }
}
