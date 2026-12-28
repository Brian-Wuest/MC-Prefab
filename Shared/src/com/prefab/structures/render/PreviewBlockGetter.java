package com.prefab.structures.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

import java.util.Map;

/**
 * A world which only contains the blocks of a structure. This lets the vanilla block renderer determine which faces are
 * hidden by other blocks in the structure, while still using the biome colors of the real world.
 */
class PreviewBlockGetter implements BlockAndTintGetter {
    private final ClientLevel level;
    private final Map<BlockPos, BlockState> blocks;

    PreviewBlockGetter(ClientLevel level, Map<BlockPos, BlockState> blocks) {
        this.level = level;
        this.blocks = blocks;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        BlockState state = this.blocks.get(pos);

        return state != null ? state : Blocks.AIR.defaultBlockState();
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return this.getBlockState(pos).getFluidState();
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public CardinalLighting cardinalLighting() {
        return this.level.cardinalLighting();
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return LevelLightEngine.EMPTY;
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver color) {
        return this.level.getBlockTint(pos, color);
    }

    @Override
    public int getHeight() {
        return this.level.getHeight();
    }

    @Override
    public int getMinY() {
        return this.level.getMinY();
    }
}
