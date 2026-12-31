/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/** The world as it will be: the game is asked what would hold there, before anything changes. */
public record ChangedLevel(ServerLevel level, ChangeSet<Content> changes) implements LevelReader {
    /** Whether a block would break or fall at the first change next to it: a torch without its wall, or sand. */
    public static boolean isLoose(LevelReader level, BlockPos pos, BlockState state) {
        return !state.canSurvive(level, pos)
                || state.getBlock() instanceof Fallable && FallingBlock.isFree(level.getBlockState(pos.below()))
                || isCut(level, pos, state);
    }

    /** A piston without its head stays, and deletes whatever is in front of it once it comes back. */
    private static boolean isCut(LevelReader level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof PistonBaseBlock) || !state.getValue(PistonBaseBlock.EXTENDED))
            return false;
        BlockState head = level.getBlockState(pos.relative(state.getValue(PistonBaseBlock.FACING)));
        return !head.is(Blocks.PISTON_HEAD) && !head.is(Blocks.MOVING_PISTON);
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        ChangeSet.Change<Content> change = changes.changes().get(new Cell(pos.getX(), pos.getY(), pos.getZ()));
        return change == null ? level.getBlockState(pos) : change.after().state();
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return this.getBlockState(pos).getFluidState();
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        ChangeSet.Change<Content> change = changes.changes().get(new Cell(pos.getX(), pos.getY(), pos.getZ()));
        return change == null ? level.getBlockEntity(pos) : change.after().createHolder(level, pos);
    }

    // --- The rest does not change

    @Override
    public @Nullable ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean isNeeded) {
        return level.getChunk(x, z, status, isNeeded);
    }

    @Override
    public boolean hasChunk(int x, int z) {
        return level.hasChunk(x, z);
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        return level.getHeight(type, x, z);
    }

    @Override
    public int getSkyDarken() {
        return level.getSkyDarken();
    }

    @Override
    public Holder<Biome> getUncachedBiome(int x, int y, int z) {
        return level.getUncachedBiome(x, y, z);
    }

    @Override
    public Holder<Biome> getBiome(int x, int y, int z) {
        return level.getBiome(x, y, z);
    }

    @Override
    public boolean isClientSide() {
        return false;
    }

    @Override
    public int getSeaLevel() {
        return level.getSeaLevel();
    }

    @Override
    public DimensionType dimensionType() {
        return level.dimensionType();
    }

    @Override
    public RegistryAccess registryAccess() {
        return level.registryAccess();
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return level.enabledFeatures();
    }

    @Override
    public EnvironmentAttributeReader environmentAttributes() {
        return level.environmentAttributes();
    }

    @Override
    public WorldBorder getWorldBorder() {
        return level.getWorldBorder();
    }

    @Override
    public @Nullable BlockGetter getChunkForCollisions(int x, int z) {
        return this;
    }

    @Override
    public List<VoxelShape> getEntityCollisions(@Nullable Entity source, AABB area) {
        return level.getEntityCollisions(source, area);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return level.getLightEngine();
    }

    @Override
    public int getHeight() {
        return level.getHeight();
    }

    @Override
    public int getMinY() {
        return level.getMinY();
    }
}
