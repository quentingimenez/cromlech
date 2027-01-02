/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.tool;

import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.jetbrains.annotations.Nullable;

/** The tool to choose blocks with. It is an item of the game with a mark: without the mod it is only a rod. */
public final class Wand {
    private static final String MARK = "cromlech_wand";
    // The game repeats a click while the button is held
    private static final int TICKS_BETWEEN_CLICKS = 5;
    private static final Map<UUID, Integer> LAST_USES = new HashMap<>();
    private static final Map<UUID, Attacked> ATTACKED = new HashMap<>();

    private Wand() {
    }

    /** The block under the attack button, and when the game last said that the button is down. */
    private record Attacked(BlockPos pos, int tick, boolean isDone) {
        boolean isStillHeld(int now) {
            return now >= tick && now - tick < TICKS_BETWEEN_CLICKS;
        }
    }

    public static void initialize() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (isHeldBy(player))
                return hand == InteractionHand.MAIN_HAND ? use(player, hit.getBlockPos()) : keepOtherHand(player);
            // Around a thin block of the preview, a click on the ground puts a block inside the preview
            if (player.getItemInHand(hand).getItem() instanceof BlockItem) {
                BlockPos placed = new BlockPlaceContext(player, hand, player.getItemInHand(hand), hit).getClickedPos();
                if (protect(player, placed) == InteractionResult.FAIL)
                    return InteractionResult.FAIL;
            }
            return protect(player, hit.getBlockPos());
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!isHeldBy(player))
                return protectInFrontOf(player, hand);
            return hand == InteractionHand.MAIN_HAND ? use(player, null) : keepOtherHand(player);
        });
        // Whoever is in front of the wand is not touched: it is a click in the air
        UseEntityCallback.EVENT.register((player, level, hand, entity,
                hit) -> isHeldBy(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity,
                hit) -> isHeldBy(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> {
            if (player instanceof ServerPlayer hitting && (isHeldBy(player) || Previews.hides(hitting, pos)))
                Previews.refuseToBreak(hitting, pos);
            if (!isHeldBy(player))
                return protect(player, pos);
            if (level.isClientSide())
                return InteractionResult.SUCCESS;
            startAttack(player, pos.immutable());
            return InteractionResult.FAIL;
        });
    }

    public static ItemStack create() {
        ItemStack wand = new ItemStack(Items.BREEZE_ROD);
        CompoundTag mark = new CompoundTag();
        mark.putBoolean(MARK, true);
        wand.set(DataComponents.CUSTOM_DATA, CustomData.of(mark));
        wand.set(DataComponents.ITEM_NAME, Component.translatable("cromlech.wand"));
        wand.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        wand.set(DataComponents.MAX_STACK_SIZE, 1);
        wand.set(DataComponents.LORE,
                new ItemLore(Stream.of("use", "attack", "sneak_use", "sneak_attack", "use_air", "swap", "sneak_swap")
                        .map(Wand::line).toList()));
        return wand;
    }

    private static Component line(String action) {
        MutableComponent text = Component.translatable("cromlech.wand." + action);
        return text.withStyle(style -> style.withItalic(false).withColor(ChatFormatting.GRAY));
    }

    public static boolean isWand(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBooleanOr(MARK, false);
    }

    public static boolean isHeldBy(Player player) {
        return isWand(player.getMainHandItem());
    }

    private static int now(Player player) {
        return player.level().getServer().getTickCount();
    }

    /** A use of the wand on a block, or in the air. */
    private static InteractionResult use(Player clicking, @Nullable BlockPos pos) {
        // Alone in their world, the mod is also in the game of the player: success sends the click to the server
        if (clicking.level().isClientSide())
            return InteractionResult.SUCCESS;
        if (clicking instanceof ServerPlayer player && isNewClick(player))
            tell(player, () -> {
                if (Carrying.isCarrying(player))
                    return Carrying.put(player);
                Workshop workshop = Workshop.of(player.level().getServer());
                // After, the building is what the player sees: it is often what they click on
                if (pos == null || workshop.mode(player.getUUID()) != PreviewMode.BEFORE)
                    return Carrying.take(player);
                return player.isShiftKeyDown()
                        ? holdOrPut(workshop, player, pos.immutable())
                        : addPoint(workshop, player, pos.immutable());
            });
        return InteractionResult.FAIL;
    }

    /** The wand does nothing by itself in the game of the player, which then tries the other hand. */
    private static InteractionResult keepOtherHand(Player clicking) {
        // It believes that it used what is there
        if (clicking instanceof ServerPlayer player)
            player.connection.send(
                    new ClientboundSetPlayerInventoryPacket(Inventory.SLOT_OFFHAND, player.getOffhandItem().copy()));
        return InteractionResult.FAIL;
    }

    // The game says again that the button is held, and says a click on a block twice: on the block, then in the air
    private static boolean isNewClick(ServerPlayer player) {
        int now = now(player);
        Integer last = LAST_USES.put(player.getUUID(), now);
        return last == null || now - last >= TICKS_BETWEEN_CLICKS || now < last;
    }

    /** The game says it again and again while the button is held. */
    private static void startAttack(Player player, BlockPos pos) {
        Attacked last = ATTACKED.get(player.getUUID());
        int now = now(player);
        if (last == null || !last.isStillHeld(now))
            ATTACKED.put(player.getUUID(), new Attacked(pos, now, false));
    }

    /**
     * The attack button was pressed, on whatever it is. In the air, the game says it once for each click. On a block,
     * it says it after the block, then at each tick while the button is held.
     */
    public static void onPunch(ServerPlayer player) {
        Attacked attacked = ATTACKED.get(player.getUUID());
        int now = now(player);
        BlockPos pos = null;
        if (attacked != null && attacked.isStillHeld(now)) {
            ATTACKED.put(player.getUUID(), new Attacked(attacked.pos(), now, true));
            if (attacked.isDone())
                return;
            pos = attacked.pos();
        }
        if (isHeldBy(player))
            punch(player, pos);
    }

    /**
     * The game of the player broke a block with the wand. The server would believe it when the last block which was hit
     * with something else is the same. Gives whether it was for the wand.
     */
    public static boolean onBroken(ServerPlayer player, BlockPos pos) {
        if (!isHeldBy(player))
            return false;
        // Reading a far place would load it
        if (player.isWithinBlockInteractionRange(pos, 1)) {
            player.connection.send(new ClientboundBlockUpdatePacket(player.level(), pos));
            Previews.refuseToBreak(player, pos);
        }
        return true;
    }

    private static void punch(ServerPlayer player, @Nullable BlockPos pos) {
        tell(player, () -> {
            if (Carrying.isCarrying(player))
                return Carrying.putBack(player);
            Workshop workshop = Workshop.of(player.level().getServer());
            if (workshop.mode(player.getUUID()) != PreviewMode.BEFORE)
                throw new Refusal("only_before");
            if (!player.isShiftKeyDown())
                return removePoint(workshop, player);
            if (pos == null)
                throw new Refusal("no_block_there");
            return toggleBlock(workshop, player, pos);
        });
    }

    /** Something to do for a player, and what to tell them. */
    @FunctionalInterface
    public interface Task {
        Component run() throws Refusal;
    }

    /** Tells the result above the hotbar. */
    public static void tell(ServerPlayer player, Task task) {
        try {
            player.sendOverlayMessage(task.run());
        } catch (Refusal refusal) {
            player.sendOverlayMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
        }
    }

    /** Adds a point, and tells what they draw once there may be a doubt. */
    public static Component addPoint(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
        Project project = workshop.addPoint(player, pos);
        int count = project.points().size();
        if (count <= 2)
            return Component.translatable("cromlech.point.added", count, pos.toShortString());
        String key = switch (project.kind()) {
            case BOX -> "cromlech.point.added.box";
            case STRAIGHT -> "cromlech.point.added.straight";
            case POLYGON -> "cromlech.point.added.polygon";
        };
        return Component.translatable(key, count, pos.toShortString());
    }

    private static Component removePoint(Workshop workshop, ServerPlayer player) throws Refusal {
        Actor actor = Actor.of(player);
        int left = workshop.edit(actor, workshop.current(actor).name(), Edit.removeLastPoint()).points().size();
        return Component.translatable("cromlech.point.removed", left + 1);
    }

    private static Component holdOrPut(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
        int held = workshop.holdOrPut(player, pos);
        return held == 0
                ? Component.translatable("cromlech.point.put", pos.toShortString())
                : Component.translatable("cromlech.point.held", held);
    }

    private static Component toggleBlock(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
        return Component.translatable(workshop.toggleBlock(player, pos) ? "cromlech.block.in" : "cromlech.block.out",
                pos.toShortString());
    }

    /** A block which is only a preview cannot be used, and hides one which should not be used by mistake. */
    private static InteractionResult protect(Player clicking, BlockPos pos) {
        if (!(clicking instanceof ServerPlayer player) || !Previews.hides(player, pos))
            return InteractionResult.PASS;
        return refuse(player);
    }

    /** A bucket looks for a block by itself, among the real ones. */
    private static InteractionResult protectInFrontOf(Player clicking, InteractionHand hand) {
        if (!(clicking instanceof ServerPlayer player) || !Previews.hidesInFrontOf(player))
            return InteractionResult.PASS;
        // The game of the player already used the item
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
        player.connection.send(new ClientboundSetPlayerInventoryPacket(slot, player.getItemInHand(hand).copy()));
        return refuse(player);
    }

    private static InteractionResult refuse(ServerPlayer player) {
        player.sendOverlayMessage(Component.translatable("cromlech.only_a_preview").withStyle(ChatFormatting.RED));
        return InteractionResult.FAIL;
    }

    /**
     * The key to swap hands goes from before to after, and changes the shape while sneaking. Gives whether it was for
     * the wand.
     */
    public static boolean onSwap(ServerPlayer player) {
        if (!isHeldBy(player))
            return false;
        Workshop workshop = Workshop.of(player.level().getServer());
        tell(player, () -> {
            // After, sneaking is only flying down
            if (player.isShiftKeyDown() && workshop.mode(player.getUUID()) == PreviewMode.BEFORE)
                return shapeText(workshop.changeShape(player).kind());
            PreviewMode mode = workshop.mode(player.getUUID()) == PreviewMode.AFTER
                    ? PreviewMode.BEFORE
                    : PreviewMode.AFTER;
            workshop.look(player, mode);
            return modeText(mode);
        });
        return true;
    }

    public static Component shapeText(ShapeKind kind) {
        return switch (kind) {
            case BOX -> Component.translatable("cromlech.shape.box");
            case STRAIGHT -> Component.translatable("cromlech.shape.straight");
            case POLYGON -> Component.translatable("cromlech.shape.polygon");
        };
    }

    public static Component modeText(PreviewMode mode) {
        return switch (mode) {
            case BEFORE -> Component.translatable("cromlech.look.before");
            case AFTER -> Component.translatable("cromlech.look.after");
            case CHANGES -> Component.translatable("cromlech.look.changes");
        };
    }

    public static void forget(ServerPlayer player) {
        LAST_USES.remove(player.getUUID());
        ATTACKED.remove(player.getUUID());
        Carrying.forget(player);
    }
}
