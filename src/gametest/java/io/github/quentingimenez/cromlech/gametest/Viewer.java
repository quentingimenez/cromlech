/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.virtualentity.api.data.DisplayEntityData;
import io.github.quentingimenez.cromlech.gui.Windows;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.project.Project;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionEvents;
import net.fabricmc.fabric.api.permission.v1.PermissionNode;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.SimpleDialog;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/** A player whose game is only what it was told: it shows what they really see. */
public final class Viewer {
    private static final int FIRST_HOTBAR_SLOT = 36;
    private static int count = 0;
    /** What a permission mod would decide, by player and by the name of the permission. */
    private static final Map<UUID, Map<String, Boolean>> DECIDED = new ConcurrentHashMap<>();

    static {
        PermissionEvents.ON_REQUEST.register(new PermissionEvents.OnRequest() {
            @Override
            public <T> @Nullable T handlePermissionRequest(PermissionContext context, PermissionNode<T> node) {
                Boolean decided = DECIDED.getOrDefault(context.uuid(), Map.of()).get(node.key().toString());
                return decided == null ? null : node.cast(decided);
            }
        });
    }

    public final ServerPlayer player;
    public final GameTestHelper helper;
    private final Connection connection;
    /** The blocks this game was told about, which are not always the real ones. */
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    private final Map<BlockPos, CompoundTag> contents = new HashMap<>();
    private final Map<Integer, ItemStack> hotbar = new HashMap<>();
    private final List<Packet<?>> packets = new ArrayList<>();

    private Viewer(GameTestHelper helper, GameType mode) {
        this(helper, mode, new GameProfile(UUID.randomUUID(), "viewer" + ++count));
    }

    private Viewer(GameTestHelper helper, GameType mode, GameProfile profile) {
        this.helper = helper;
        this.connection = connect(profile, this::receive);
        this.player = join(helper.getLevel(), profile, mode, connection);
        this.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 5, 4))));
        this.forgetPackets();
    }

    private static Connection connect(GameProfile profile, Consumer<Packet<?>> receiver) {
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush) {
                receiver.accept(packet);
            }
        };
        new EmbeddedChannel(connection);
        // Done while logging in
        connection.getPacketContext().set((PacketContext.Key<GameProfile>) PacketContext.GAME_PROFILE, profile);
        return connection;
    }

    private static ServerPlayer join(ServerLevel level, GameProfile profile, GameType mode, Connection connection) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(mode);
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        return player;
    }

    /** Somebody who is online and looks at nothing, outside of the tests of the game. */
    static ServerPlayer join(ServerLevel level, String name) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        return join(level, profile, GameType.CREATIVE, connect(profile, packet -> {
        }));
    }

    /** Goes there, and tells the server like a real game does. */
    public void standAt(Vec3 place) {
        this.forgetPackets();
        player.teleportTo(level(), place.x, place.y, place.z, EnumSet.noneOf(Relative.class), 0, 0, true);
        for (Packet<?> packet : List.copyOf(packets))
            if (packet instanceof ClientboundPlayerPositionPacket position)
                player.connection.handleAcceptTeleportPacket(
                        new ServerboundAcceptTeleportationPacket(position.id(), place.x, place.y, place.z, 0, 0));
    }

    /** Somebody who builds: an operator who flies. */
    public static Viewer builder(GameTestHelper helper) {
        Viewer viewer = new Viewer(helper, GameType.CREATIVE);
        viewer.op();
        return viewer;
    }

    public static Viewer visitor(GameTestHelper helper, GameType mode) {
        return new Viewer(helper, mode);
    }

    /** Closes the game, like after a lost connection. */
    public void disconnect() {
        connection.disconnect(new DisconnectionDetails(Component.literal("Closed")));
        connection.handleDisconnection();
    }

    /** The same player, in a game which knows nothing yet. */
    public Viewer comeBack() {
        return new Viewer(helper, GameType.CREATIVE, player.getGameProfile());
    }

    public void op() {
        helper.getLevel().getServer().getPlayerList().op(player.nameAndId(),
                Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
    }

    public void deop() {
        helper.getLevel().getServer().getPlayerList().deop(player.nameAndId());
    }

    /** As a permission mod does, whatever the level of the player. */
    public void decide(String permission, boolean isAllowed) {
        DECIDED.computeIfAbsent(player.getUUID(), any -> new ConcurrentHashMap<>()).put(permission, isAllowed);
    }

    /** Ends the test and leaves nothing behind. */
    public static void leave(Viewer... viewers) {
        for (Viewer viewer : viewers) {
            Workshop workshop = viewer.workshop();
            for (Project project : List.copyOf(workshop.store().all()))
                if (project.owner().equals(viewer.player.getUUID()))
                    workshop.store().remove(project.name());
            viewer.deop();
            DECIDED.remove(viewer.player.getUUID());
            viewer.helper.getLevel().getServer().getPlayerList().remove(viewer.player);
        }
    }

    private void receive(Packet<?> packet) {
        switch (packet) {
            case ClientboundBundlePacket bundle -> bundle.subPackets().forEach(this::receive);
            case ClientboundBlockUpdatePacket update -> this.see(update.getPos(), update.getBlockState());
            case ClientboundSectionBlocksUpdatePacket update ->
                update.runUpdates((pos, state) -> this.see(pos.immutable(), state));
            case ClientboundBlockEntityDataPacket data -> contents.put(data.getPos(), data.getTag());
            case ClientboundSetPlayerInventoryPacket item -> hotbar.put(item.slot(), item.contents());
            case ClientboundContainerSetContentPacket all when all.containerId() == 0 -> {
                for (int slot = 0; slot < Inventory.getSelectionSize(); slot++)
                    hotbar.put(slot, all.items().get(FIRST_HOTBAR_SLOT + slot));
            }
            default -> {
            }
        }
        packets.add(packet);
    }

    private void see(BlockPos pos, BlockState state) {
        blocks.put(pos, state);
        contents.remove(pos);
    }

    public void forgetPackets() {
        packets.clear();
    }

    public List<Packet<?>> packets() {
        return packets;
    }

    /** The block this player sees there. */
    public BlockState sees(BlockPos relative) {
        BlockPos pos = helper.absolutePos(relative);
        return blocks.getOrDefault(pos, helper.getLevel().getBlockState(pos));
    }

    @Nullable
    public CompoundTag seesInside(BlockPos relative) {
        return contents.get(helper.absolutePos(relative));
    }

    public ItemStack seesInSlot(int slot) {
        return hotbar.getOrDefault(slot, player.getInventory().getItem(slot));
    }

    public boolean wasToldAbout(BlockPos relative) {
        return blocks.containsKey(helper.absolutePos(relative));
    }

    /** The blocks used to draw what was sent since the packets were forgotten. */
    public Set<BlockState> drawnWith() {
        Set<BlockState> states = new HashSet<>();
        for (Packet<?> packet : packets)
            if (packet instanceof ClientboundSetEntityDataPacket data)
                data.packedItems().stream().map(item -> item.value()).filter(BlockState.class::isInstance)
                        .map(BlockState.class::cast).forEach(states::add);
        return states;
    }

    /** How many panels of a color were shown since the packets were forgotten, whatever their opacity. */
    public long countPanels(int color) {
        return packets.stream().filter(ClientboundSetEntityDataPacket.class::isInstance)
                .flatMap(packet -> ((ClientboundSetEntityDataPacket) packet).packedItems().stream())
                .filter(item -> item.id() == DisplayEntityData.Text.BACKGROUND.id()
                        && item.value() instanceof Integer argb && (argb & 0xFFFFFF) == color)
                .count();
    }

    /** How thick the lines made of a block are. */
    public Set<Float> thicknessOf(Block block) {
        Set<Float> found = new HashSet<>();
        for (Packet<?> packet : packets) {
            if (packet instanceof ClientboundSetEntityDataPacket data
                    && data.packedItems().stream().anyMatch(item -> block.defaultBlockState().equals(item.value())))
                data.packedItems().stream().filter(item -> item.id() == DisplayEntityData.SCALE.id())
                        .map(item -> (Vector3fc) item.value())
                        .forEach(scale -> found.add(Math.min(scale.x(), Math.min(scale.y(), scale.z()))));
        }
        return found;
    }

    /** The names of the texts told since the packets were forgotten. */
    /** What the mod told. */
    public List<String> told() {
        return this.told(any -> true);
    }

    /** Only what stays in the chat. */
    public List<String> chat() {
        return this.told(chat -> !chat.overlay());
    }

    private List<String> told(Predicate<ClientboundSystemChatPacket> wanted) {
        List<String> keys = new ArrayList<>();
        for (Packet<?> packet : packets)
            if (packet instanceof ClientboundSystemChatPacket chat && wanted.test(chat))
                // A refusal is inside an empty text
                Stream.concat(Stream.of(chat.content()), chat.content().getSiblings().stream()).map(Viewer::key)
                        .filter(key -> key.startsWith("cromlech.")).forEach(keys::add);
        return keys;
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    private Dialog window() {
        for (Packet<?> packet : packets.reversed())
            if (packet instanceof ClientboundShowDialogPacket window)
                return window.dialog().value();
        throw helper.assertionException("No window is open");
    }

    /** The title and the lines of the last window. */
    public List<String> reads() {
        Dialog window = this.window();
        List<String> keys = new ArrayList<>(List.of(key(window.common().title())));
        window.common().body().forEach(line -> keys.add(key(((PlainMessage) line).contents())));
        return keys;
    }

    /** Clicks this button of the last window, which can be done again after it was closed. */
    public void clicks(String label) {
        List<ActionButton> buttons = switch (this.window()) {
            case SimpleDialog simple -> simple.mainActions();
            case MultiActionDialog list -> list.actions();
            default -> List.of();
        };
        ActionButton button = buttons.stream().filter(one -> key(one.button().label()).equals(label)).findFirst()
                .orElseThrow(() -> helper.assertionException("No button " + label));
        ClickEvent click = button.action().orElseThrow().createAction(Map.of()).orElseThrow();
        this.answers(((ClickEvent.Custom) click).payload());
    }

    public void answers(Optional<Tag> payload) {
        player.connection.handleCustomClickAction(new ServerboundCustomClickActionPacket(Windows.ACTION, payload));
    }

    public Workshop workshop() {
        return Workshop.of(helper.getLevel().getServer());
    }

    public Actor actor() {
        return Actor.of(player);
    }

    public ServerLevel level() {
        return helper.getLevel();
    }

    /** Types a command, and gives the texts it answers. */
    public List<String> types(String command) {
        this.forgetPackets();
        level().getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), command);
        return this.told();
    }

    /** Something which must not be refused. */
    @FunctionalInterface
    public interface Allowed<T> {
        T run() throws Refusal;
    }

    public <T> T can(Allowed<T> action) {
        try {
            return action.run();
        } catch (Refusal refusal) {
            throw helper.assertionException("Refused: " + refusal.getKey());
        }
    }

    /** Checks the reason of a refusal. */
    public void cannot(String key, Allowed<?> action) {
        try {
            action.run();
        } catch (Refusal refusal) {
            helper.assertTrue(refusal.getKey().equals(key), "Refused because of " + refusal.getKey() + ", not " + key);
            return;
        }
        throw helper.assertionException("Not refused: " + key);
    }

    /** A new project between two points. */
    public Project box(BlockPos one, BlockPos other) {
        Project project = this.can(() -> this.workshop().create(this.actor(), null, level().dimension()));
        this.edit(Edit.addPoint(helper.absolutePos(one), level().dimension()));
        this.edit(Edit.addPoint(helper.absolutePos(other), level().dimension()));
        return project;
    }

    public Project edit(Edit edit) {
        return this.can(() -> this.workshop().edit(this.actor(), this.workshop().current(this.actor()).name(), edit));
    }

    public void withProject(Consumer<Project> check) {
        check.accept(this.can(() -> this.workshop().current(this.actor())));
    }
}
