/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.quentingimenez.cromlech.apply.LargeGameTest.Site;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Frozen;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Around the place where a large change is under way, and what players do there meanwhile. */
public class StillGameTest {
    private static final int SIDE = LargeGameTest.SIDE;
    private static final BlockPos BY = LargeGameTest.BY;

    /** The last block to the west which nobody may change: the next one is only still. */
    private static BlockPos edge(Site site, int y, int z) {
        BlockPos.MutableBlockPos pos = site.at(new BlockPos(0, y, z)).mutable();
        while (Frozen.refuses(site.level, pos.west()))
            pos.move(Direction.WEST);
        site.helper.assertTrue(Frozen.holds(site.level, pos.west()), "Nothing is still around");
        return pos.immutable();
    }

    private static Site thenStart(Site site) {
        return site.then(() -> {
            site.viewer.edit(Edit.move(BY, false));
            site.viewer.can(() -> site.works().request(site.viewer.player, Order.Kind.APPLY, null));
            site.slowDown();
        });
    }

    private static Site thenEndTheWork(Site site) {
        return site.thenWait("work", () -> !site.works().isBusy(site.viewer.player));
    }

    /** The game drops the block, then takes it away: refused, it would be there twice. */
    @GameTest(maxTicks = 8000)
    public void whatExplodesNextToItDoublesNothing(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos box = new BlockPos(-16, 8, 5);
        site.then(() -> {
            site.set(box, Blocks.SHULKER_BOX.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(box))).setItem(0, new ItemStack(Items.DIAMOND, 5));
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            helper.assertTrue(edge(site, 8, 5).equals(site.at(box)), "Not at the edge: " + edge(site, 8, 5));
            Vec3 next = Vec3.atCenterOf(site.at(box).west(2));
            site.set(box.west(), Blocks.GLASS.defaultBlockState());
            site.level.explode(null, next.x, next.y, next.z, 4, Level.ExplosionInteraction.TNT);
            helper.assertTrue(site.level.getBlockState(site.at(box.west())).isAir(), "Nothing exploded");
            helper.assertTrue(site.level.getBlockEntity(site.at(box)) instanceof Container there
                    && there.countItem(Items.DIAMOND) == 5, "The box is gone");
            helper.assertTrue(site.items().stream().noneMatch(item -> item.getItem().is(Items.SHULKER_BOX)),
                    "It is there twice");
        });
        thenEndTheWork(site).then(() -> site.isMoved(true)).thenEnd();
    }

    /** What it shows is written down already: dropped as well, it would be there twice once this is done again. */
    @GameTest(maxTicks = 8000)
    public void aFrameWhichIsHitFromOutsideKeepsItsItem(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos wall = new BlockPos(-16, 8, 5);
        AtomicReference<ItemFrame> frame = new AtomicReference<>();
        site.then(() -> {
            site.set(wall, Blocks.STONE.defaultBlockState());
            frame.set(new ItemFrame(site.level, site.at(wall).above(), Direction.UP));
            frame.get().setItem(new ItemStack(Items.DIAMOND), false);
            site.level.addFreshEntity(frame.get());
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            Vec3 next = Vec3.atCenterOf(site.at(wall).above().west(2));
            site.level.explode(null, next.x, next.y, next.z, 4, Level.ExplosionInteraction.TNT);
            frame.get().hurtServer(site.level, site.level.damageSources().generic(), 1);
            helper.assertTrue(!frame.get().isRemoved() && frame.get().getItem().is(Items.DIAMOND), "It was hit");
            helper.assertTrue(site.items().stream().noneMatch(item -> item.getItem().is(Items.DIAMOND)), "Dropped");
        });
        thenEndTheWork(site).then(() -> {
            site.isMoved(true);
            Vec3 next = Vec3.atCenterOf(site.at(wall).above().west(2));
            site.level.explode(null, next.x, next.y, next.z, 4, Level.ExplosionInteraction.TNT);
            helper.assertTrue(frame.get().isRemoved() || frame.get().getItem().isEmpty(), "Nothing can hit it now");
            site.items().forEach(ItemEntity::discard);
        }).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void whatLosesItsWallIsNotDoubled(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos torch = new BlockPos(-16, 8, 5);
        site.then(() -> {
            site.set(torch.west(), Blocks.STONE.defaultBlockState());
            site.set(torch, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.EAST));
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            site.set(torch.west(), Blocks.AIR.defaultBlockState());
            boolean isThere = site.level.getBlockState(site.at(torch)).is(Blocks.WALL_TORCH);
            helper.assertTrue(isThere == site.items().stream().noneMatch(item -> item.getItem().is(Items.TORCH)),
                    "On the wall and on the ground");
        });
        thenEndTheWork(site).then(() -> site.isMoved(true)).thenEnd();
    }

    /** What is told to a block from outside waits, and is not forgotten. */
    @GameTest(maxTicks = 8000)
    public void aSignalFromOutsideWaits(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos tnt = new BlockPos(-16, 8, 5);
        BlockPos lamp = new BlockPos(-16, 8, 9);
        site.then(() -> {
            site.set(tnt, Blocks.TNT.defaultBlockState());
            site.set(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
        });
        AABB around = new AABB(site.at(tnt)).inflate(5);
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            site.set(tnt.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            site.set(lamp.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            helper.assertTrue(site.level.getBlockState(site.at(tnt)).is(Blocks.TNT), "It is gone");
            helper.assertTrue(site.level.getEntitiesOfClass(PrimedTnt.class, around).isEmpty(), "It is there twice");
        });
        thenEndTheWork(site).then(() -> {
            List<PrimedTnt> lit = site.level.getEntitiesOfClass(PrimedTnt.class, around);
            lit.forEach(PrimedTnt::discard);
            site.isMoved(true);
            helper.assertTrue(site.level.getBlockState(site.at(lamp)).getValue(BlockStateProperties.LIT),
                    "The lamp was never told");
            helper.assertTrue(lit.size() == 1 && site.level.getBlockState(site.at(tnt)).isAir(),
                    "Lit: " + lit.size() + ", " + site.level.getBlockState(site.at(tnt)));
        }).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void aBucketTakesNothingThere(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos lava = new BlockPos(-8, 1, 5);
        AtomicReference<Viewer> guest = new AtomicReference<>();
        site.then(() -> {
            for (Direction side : Direction.values())
                if (side != Direction.UP)
                    site.set(lava.relative(side), Blocks.STONE.defaultBlockState());
            site.set(lava, Blocks.LAVA.defaultBlockState());
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            Viewer one = guest.get();
            one.standAt(Vec3.atBottomCenterOf(site.at(lava.west())).add(0, 1, 0));
            one.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(site.at(lava)));
            one.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET));
            one.player.gameMode.useItem(one.player, site.level, one.player.getMainHandItem(),
                    InteractionHand.MAIN_HAND);
            helper.assertTrue(site.level.getBlockState(site.at(lava)).is(Blocks.LAVA), "The lava is gone");
            helper.assertTrue(one.player.getMainHandItem().is(Items.BUCKET),
                    "It is there twice: " + one.player.getMainHandItem());
        });
        thenEndTheWork(site).then(() -> {
            Viewer one = guest.get();
            one.player.gameMode.useItem(one.player, site.level, one.player.getMainHandItem(),
                    InteractionHand.MAIN_HAND);
            helper.assertTrue(one.player.getMainHandItem().is(Items.LAVA_BUCKET), "Still refused afterwards");
            Viewer.leave(one);
        }).thenEnd();
    }

    /** The file of the history already tells that it moves: after a crash, it would be there twice. */
    @GameTest(maxTicks = 8000)
    public void nobodyPicksUpWhatMoves(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<ItemEntity> item = new AtomicReference<>();
        AtomicReference<Viewer> guest = new AtomicReference<>();
        AtomicReference<Job> job = new AtomicReference<>();
        site.then(() -> {
            Vec3 place = Vec3.atBottomCenterOf(site.at(new BlockPos(0, SIDE, 9)));
            item.set(new ItemEntity(site.level, place.x, place.y, place.z, new ItemStack(Items.DIAMOND), 0, 0, 0));
            item.get().setNoPickUpDelay();
            site.level.addFreshEntity(item.get());
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
        });
        thenStart(site).then(() -> job.set(site.works().jobs.getLast()))
                .thenWait("save", () -> job.get().isSavedOrWritten()).then(() -> {
                    helper.assertFalse(job.get().isWriting(), "Too late for this test");
                    Viewer one = guest.get();
                    one.standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(-1, SIDE, 9))));
                    one.player.doTick();
                    helper.assertTrue(one.player.getInventory().countItem(Items.DIAMOND) == 0, "Picked up");
                    helper.assertFalse(item.get().isRemoved(), "It is gone");
                    Viewer.leave(one);
                });
        thenEndTheWork(site).then(() -> {
            site.isMoved(true);
            helper.assertTrue(
                    site.items().stream().anyMatch(
                            one -> one.getItem().is(Items.DIAMOND) && one.getZ() > site.from.getZ() + BY.getZ()),
                    "It did not follow");
        }).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void whoeverSitsThereMayGetOut(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Viewer> guest = new AtomicReference<>();
        BlockPos place = new BlockPos(-20, 0, 5);
        site.then(() -> {
            site.set(place.below(), Blocks.STONE.defaultBlockState());
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(place)));
            var cart = EntityTypes.MINECART.create(site.level, EntitySpawnReason.COMMAND);
            cart.setPos(Vec3.atBottomCenterOf(site.at(place)));
            site.level.addFreshEntity(cart);
            helper.assertTrue(guest.get().player.startRiding(cart), "Not in the cart");
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            helper.assertTrue(guest.get().player.isPassenger(), "Out already");
            guest.get().player.setShiftKeyDown(true);
        });
        site.sequence.thenIdle(3);
        site.then(() -> {
            helper.assertTrue(site.isWriting(), "It is over already");
            helper.assertFalse(guest.get().player.isPassenger(), "Caught in the cart");
            Viewer.leave(guest.get());
        });
        thenEndTheWork(site).then(() -> site.isMoved(true)).thenEnd();
    }

    /** It rolled away since: what it holds is written in the history, and must not change any more. */
    @GameTest(maxTicks = 8000)
    public void aCartWhichRolledAwayIsStoppedToo(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<MinecartChest> cart = new AtomicReference<>();
        AtomicReference<Job> job = new AtomicReference<>();
        BlockPos away = new BlockPos(-56, 5, 5);
        site.then(() -> {
            cart.set(EntityTypes.CHEST_MINECART.create(site.level, EntitySpawnReason.COMMAND));
            cart.get().setPos(Vec3.atBottomCenterOf(site.at(new BlockPos(5, 1, 5))));
            cart.get().setItem(0, new ItemStack(Items.DIAMOND, 64));
            site.level.addFreshEntity(cart.get());
            site.viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(true);
            site.set(away.below(), Blocks.HOPPER.defaultBlockState());
            MinecartChest there = (MinecartChest) site.level.getEntity(cart.get().getUUID());
            there.setPos(Vec3.atBottomCenterOf(site.at(away)));
            cart.set(there);
        }).thenWait("hopper", () -> hopper(site, away) > 2).then(() -> {
            site.viewer.can(() -> site.works().request(site.viewer.player, Order.Kind.UNDO, null));
            site.slowDown();
            job.set(site.works().jobs.getLast());
        }).thenWait("save", () -> job.get().isSavedOrWritten()).then(() -> {
            int written = diamonds(job.get().numbered.saved().decorations().getFirst());
            helper.assertTrue(written + hopper(site, away) == 64,
                    written + " in the history and " + hopper(site, away) + " in the hopper");
        });
        AtomicReference<Integer> count = new AtomicReference<>();
        site.then(() -> count.set(hopper(site, away)));
        site.sequence.thenIdle(20);
        site.then(() -> helper.assertTrue(hopper(site, away) == count.get(),
                "After a crash, " + (hopper(site, away) - count.get()) + " would be there twice"));
        thenEndTheWork(site).then(() -> site.isMoved(false)).thenEnd();
    }

    private static int hopper(Site site, BlockPos away) {
        return ((Container) site.level.getBlockEntity(site.at(away.below()))).countItem(Items.DIAMOND);
    }

    private static int diamonds(Decoration decoration) {
        return decoration.data().getListOrEmpty("Items").compoundStream().mapToInt(item -> item.getIntOr("count", 0))
                .sum();
    }

    /** Who may do it is asked again once it is worked out, for the changes of the others too. */
    @GameTest(maxTicks = 8000)
    public void whoeverMayNotAnyMoreIsRefused(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Viewer> other = new AtomicReference<>();
        site.then(() -> site.viewer.edit(Edit.move(BY, false))).thenRequest(Order.Kind.APPLY).then(() -> {
            other.set(Viewer.builder(helper));
            ServerLevel level = site.level;
            level.getServer().getPlayerList().op(other.get().player.nameAndId(),
                    Optional.of(LevelBasedPermissionSet.OWNER), Optional.empty());
            int number = LargeGameTest.last(site, site.works());
            other.get().can(() -> site.works().request(other.get().player, Order.Kind.UNDO, number));
            // May still change the world, but only with what is theirs
            other.get().op();
        }).thenWait("work", () -> !site.works().isBusy(other.get().player)).then(() -> {
            site.isMoved(true);
            helper.assertTrue(other.get().told().contains("cromlech.refusal.not_yours"), "Told: " + other.get().told());
            Viewer.leave(other.get());
        }).thenEnd();
    }

    /** Few blocks change, but all the rooms are looked at: that is not for one tick either. */
    @GameTest(maxTicks = 8000)
    public void anEmptyPlaceIsLargeToo(GameTestHelper helper) {
        Site site = new Site(helper);
        site.then(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(0, 1, 0, SIDE - 1, SIDE - 1, SIDE - 1))
                if (pos.getX() < SIDE - 1 || pos.getY() < SIDE - 1 || pos.getZ() < SIDE - 1)
                    site.level.setBlock(site.at(pos), Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
            site.viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> site.isMoved(true)).thenRequest(Order.Kind.UNDO)
                .then(() -> site.isMoved(false)).thenEnd();
    }

    /** Whatever happens to the change, the game has to save the world after it. */
    @GameTest(maxTicks = 8000)
    public void aFailureDoesNotKeepTheServerFromStopping(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Works> works = new AtomicReference<>();
        site.then(() -> works.set(LargeGameTest.cutWorks(site)))
                .thenWait("some blocks", () -> LargeGameTest.isWritingAfterTick(works.get())).then(() -> {
                    Job job = works.get().jobs.getFirst();
                    int number = job.numbered.order().number();
                    Order order = job.numbered.order();
                    job.writing = new Writing(new Order(order.kind(), order.number(), order.before(), order.after(),
                            order.level(), alwaysFailing(order.changes()), order.decorations(), order.space(),
                            order.extras(), order.report(), order.touched()), 1, job.numbered.chunks());
                    try {
                        works.get().close();
                    } catch (IllegalStateException escaped) {
                        throw helper.assertionException("The world would not be saved");
                    }
                    helper.assertTrue(works.get().history().open().contains(number), "Nothing would finish it");
                    job.frozen.melt();
                    works.get().history().drop(number, null);
                }).thenEnd();
    }

    /** The next start would fail the same way, and the server would never start again. */
    @GameTest(maxTicks = 8000)
    public void aRecoveryWhichFailsDoesNotStopTheServer(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Works> works = new AtomicReference<>();
        AtomicReference<Integer> number = new AtomicReference<>();
        site.then(() -> works.set(LargeGameTest.cutWorks(site)))
                .thenWait("some blocks", () -> LargeGameTest.isWritingAfterTick(works.get())).then(() -> {
                    Job job = works.get().jobs.getFirst();
                    Saved saved = job.numbered.saved();
                    number.set(saved.entry().number());
                    job.frozen.melt();
                    works.get().jobs.clear();
                    works.get().cut.add(new Saved(saved.entry(), alwaysFailing(saved.changes()), saved.decorations(),
                            saved.space(), saved.extras()));
                }).thenWait("recovery", () -> {
                    try {
                        works.get().tick();
                    } catch (IllegalStateException escaped) {
                        throw helper.assertionException("The server would stop at each start");
                    }
                    return works.get().cut.isEmpty();
                }).then(() -> {
                    helper.assertTrue(works.get().history().open().contains(number.get()), "Never tried again");
                    works.get().history().drop(number.get(), null);
                }).thenEnd();
    }

    /** A sign which shows the name of somebody looks for them in the world: only the server may do it. */
    @GameTest(maxTicks = 8000)
    public void nobodyIsLookedForBesideTheServer(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<String> from = new AtomicReference<>("");
        BlockPos sign = new BlockPos(5, 1, 5);
        site.then(() -> {
            BlockPos place = site.at(new BlockPos(-8, 30, 5));
            ArmorStand looked = new ArmorStand(site.level, place.getX(), place.getY(), place.getZ()) {
                @Override
                public Component getDisplayName() {
                    if (!site.level.getServer().isSameThread())
                        from.set(Thread.currentThread().getName());
                    return super.getDisplayName();
                }
            };
            looked.setNoGravity(true);
            looked.addTag("cromlech_looked_for");
            site.level.addFreshEntity(looked);
            CompoundTag data = new CompoundTag();
            try {
                data = TagParser.parseCompoundFully("{id:'minecraft:sign',allow_op_features:1b,front_text:"
                        + "{messages:[{selector:'@e[tag=cromlech_looked_for]'},'','','']}}");
            } catch (CommandSyntaxException impossible) {
                throw new IllegalStateException(impossible);
            }
            site.set(sign, Blocks.OAK_SIGN.defaultBlockState());
            site.level.setBlockEntity(BlockEntity.loadStatic(site.at(sign), Blocks.OAK_SIGN.defaultBlockState(), data,
                    site.level.registryAccess()));
            helper.assertTrue(selects(site, sign), "Nothing to look for");
            site.viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(true);
            helper.assertTrue(selects(site, sign.offset(BY)), "The sign does not look for anybody any more");
            helper.assertTrue(from.get().isEmpty(), "Looked for by " + from.get());
        }).thenEnd();
    }

    private static boolean selects(Site site, BlockPos sign) {
        return Content.read(site.level, site.at(sign)).data().toString().contains("@e[tag=cromlech_looked_for]");
    }

    /** On top of a cellar, there is the ground. */
    @GameTest(maxTicks = 8000)
    public void whoeverArrivesInsideIsNotBuried(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Viewer> guest = new AtomicReference<>();
        site.then(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(6, SIDE + 1, 6, 14, SIDE + 7, 14))
                site.set(pos, Blocks.STONE.defaultBlockState());
        });
        thenStart(site).thenWait("some blocks", site::isWriting).then(() -> {
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(10, 1, 10))));
        });
        site.sequence.thenIdle(3);
        site.then(() -> {
            helper.assertTrue(site.isWriting(), "It is over already");
            helper.assertTrue(guest.get().player.getY() > site.from.getY() + SIDE, "Still inside");
            helper.assertTrue(site.level.noCollision(guest.get().player),
                    "In the ground at " + guest.get().player.position().subtract(Vec3.atLowerCornerOf(site.from)));
            Viewer.leave(guest.get());
        });
        thenEndTheWork(site).then(() -> site.isMoved(true)).thenEnd();
    }

    /** Neither written nor put back. */
    private static ChangeSet<Content> alwaysFailing(ChangeSet<Content> all) {
        Changes<Content> changes = new Changes<>(all.changes()) {
            @Override
            public Set<Map.Entry<Cell, Change<Content>>> entrySet() {
                return new AbstractSet<>() {
                    @Override
                    public int size() {
                        return 1;
                    }

                    @Override
                    public Iterator<Map.Entry<Cell, Change<Content>>> iterator() {
                        return Stream.<Map.Entry<Cell, Change<Content>>>generate(() -> {
                            throw new IllegalStateException("On purpose");
                        }).iterator();
                    }
                };
            }

            @Override
            public void forEach(BiConsumer<? super Cell, ? super Change<Content>> action) {
                throw new IllegalStateException("On purpose");
            }
        };
        return new ChangeSet<>(changes);
    }
}
