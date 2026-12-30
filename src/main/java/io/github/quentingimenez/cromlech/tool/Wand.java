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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** The tool to choose blocks with. It is an item of the game with a mark: without the mod it is only a rod. */
public final class Wand {
    private static final String MARK = "cromlech_wand";
    // The game repeats a click while the button is held
    private static final int TICKS_BETWEEN_CLICKS = 5;
    private static final Map<UUID, Integer> LAST_CLICKS = new HashMap<>();

    private Wand() {
    }

    /** What a click does. */
    @FunctionalInterface
    private interface Click {
        Component apply(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal;
    }

    public static void initialize() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (isHeldBy(player) && hand == InteractionHand.MAIN_HAND)
                return click(player, hit.getBlockPos(), player.isShiftKeyDown() ? Wand::holdOrPut : Wand::addPoint);
            return protect(player, hit.getBlockPos());
        });
        AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> {
            if (isHeldBy(player))
                return click(player, pos, player.isShiftKeyDown() ? Wand::toggleBlock : Wand::removePoint);
            return protect(player, pos);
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
        wand.set(DataComponents.LORE, new ItemLore(
                List.of(line("use"), line("attack"), line("sneak_use"), line("sneak_attack"), line("swap"))));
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

    private static InteractionResult click(Player clicking, BlockPos pos, Click action) {
        // Alone in their world, the mod is also in the game of the player: success sends the click to the server
        if (clicking.level().isClientSide())
            return InteractionResult.SUCCESS;
        if (clicking instanceof ServerPlayer player && isNewClick(player))
            tell(player, () -> action.apply(Workshop.of(player.level().getServer()), player, pos.immutable()));
        return InteractionResult.FAIL;
    }

    private static boolean isNewClick(ServerPlayer player) {
        int now = player.level().getServer().getTickCount();
        Integer last = LAST_CLICKS.put(player.getUUID(), now);
        return last == null || now - last >= TICKS_BETWEEN_CLICKS || now < last;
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

    private static Component addPoint(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
        Project project = workshop.addPoint(player, pos);
        return Component.translatable("cromlech.point.added", project.points().size(), pos.toShortString());
    }

    private static Component removePoint(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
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
        player.sendOverlayMessage(Component.translatable("cromlech.only_a_preview").withStyle(ChatFormatting.RED));
        return InteractionResult.FAIL;
    }

    /** The key to swap hands goes from before to after. Gives whether it was for the wand. */
    public static boolean onSwap(ServerPlayer player) {
        if (!isHeldBy(player))
            return false;
        Workshop workshop = Workshop.of(player.level().getServer());
        tell(player, () -> {
            PreviewMode mode = workshop.mode(player.getUUID()) == PreviewMode.AFTER
                    ? PreviewMode.BEFORE
                    : PreviewMode.AFTER;
            workshop.look(player, mode);
            return modeText(mode);
        });
        return true;
    }

    public static Component modeText(PreviewMode mode) {
        return switch (mode) {
            case BEFORE -> Component.translatable("cromlech.look.before");
            case AFTER -> Component.translatable("cromlech.look.after");
            case CHANGES -> Component.translatable("cromlech.look.changes");
        };
    }

    public static void forget(ServerPlayer player) {
        LAST_CLICKS.remove(player.getUUID());
    }
}
