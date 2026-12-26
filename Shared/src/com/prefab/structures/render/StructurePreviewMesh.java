package com.prefab.structures.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The translucent blocks of a structure preview.
 * <p>
 * The blocks are converted to vertices once and are then kept on the video card, so drawing them each frame is cheap no
 * matter how large the structure is. Only the order in which the faces are drawn has to be updated when the player moves.
 */
class StructurePreviewMesh implements AutoCloseable {
    private static final int VERTICES_PER_QUAD = 4;
    private static final int INDICES_PER_QUAD = 6;

    /**
     * How far (squared) the camera has to move before the faces are sorted again.
     */
    private static final double SORT_DISTANCE_SQUARED = 1.0;

    private final BlockPos origin;
    private final BlockStateModelSet models;
    private final int opacity;
    private GpuBuffer vertexBuffer;
    private GpuBuffer indexBuffer;
    private MeshData.SortState sortState;
    private int indexCount;
    private Vec3 lastSortPosition;
    private CompletableFuture<ByteBuffer> pendingSort;
    private PreparedRenderType preparedRenderType;

    /**
     * @param opacity The opacity of the blocks in percent.
     */
    StructurePreviewMesh(ClientLevel level, BlockPos origin, Map<BlockPos, BlockState> blocks, int opacity) {
        this.origin = origin;
        this.opacity = opacity;
        this.models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        this.build(level, blocks);
    }

    private StructurePreviewMesh(int opacity) {
        this.origin = BlockPos.ZERO;
        this.opacity = opacity;
        this.models = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
    }

    /**
     * @return A mesh which doesn't show anything.
     */
    static StructurePreviewMesh empty(int opacity) {
        return new StructurePreviewMesh(opacity);
    }

    /**
     * @param opacity The opacity which is currently configured.
     * @return False when the opacity was changed or the block models were re-loaded (I.E. a resource pack was changed)
     * since this mesh was created.
     */
    boolean isValid(int opacity) {
        return this.opacity == opacity && this.models == Minecraft.getInstance().getModelManager().getBlockStateModelSet();
    }

    private static RenderType renderType() {
        return RenderTypes.translucentMovingBlock();
    }

    private void build(ClientLevel level, Map<BlockPos, BlockState> blocks) {
        PreviewBlockGetter previewLevel = new PreviewBlockGetter(level, blocks);
        RenderType renderType = StructurePreviewMesh.renderType();

        try (ByteBufferBuilder bytes = new ByteBufferBuilder(RenderType.BIG_BUFFER_SIZE)) {
            BufferBuilder buffer = new BufferBuilder(bytes, renderType.primitiveTopology(), renderType.format());

            this.addBlocks(previewLevel, blocks, buffer);

            try (MeshData mesh = buffer.build()) {
                if (mesh == null) {
                    return;
                }

                int vertexCount = mesh.drawState().vertexCount();

                this.sortState = new MeshData.SortState(
                        StructurePreviewMesh.getFaceCenters(mesh.vertexBuffer(), vertexCount, renderType.format().getElement("Position").offset()),
                        mesh.drawState().indexType());
                this.indexCount = mesh.drawState().indexCount();
                this.vertexBuffer = RenderSystem.getDevice().createBuffer(
                        () -> "Prefab structure preview vertices", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
            }
        }
    }

    /**
     * This does the same as {@link MeshData#decodeQuadCentroids}, but it also works when another mod adds more data to each
     * vertex. Iris does this when a shader pack is active.
     */
    private static CompactVectorArray getFaceCenters(ByteBuffer vertices, int vertexCount, int positionOffset) {
        CompactVectorArray centers = new CompactVectorArray(vertexCount / VERTICES_PER_QUAD);
        int vertexSize = vertices.remaining() / vertexCount;

        for (int face = 0; face < centers.size(); face++) {
            int first = vertices.position() + face * VERTICES_PER_QUAD * vertexSize + positionOffset;
            int opposite = first + vertexSize * 2;

            centers.set(face,
                    (vertices.getFloat(first) + vertices.getFloat(opposite)) / 2.0F,
                    (vertices.getFloat(first + 4) + vertices.getFloat(opposite + 4)) / 2.0F,
                    (vertices.getFloat(first + 8) + vertices.getFloat(opposite + 8)) / 2.0F);
        }

        return centers;
    }

    private void addBlocks(PreviewBlockGetter level, Map<BlockPos, BlockState> blocks, VertexConsumer buffer) {
        Minecraft minecraft = Minecraft.getInstance();
        ModelBlockRenderer blockRenderer = new ModelBlockRenderer(true, true, minecraft.getBlockColors());
        FluidRenderer fluidRenderer = new FluidRenderer(minecraft.getModelManager().getFluidStateModelSet());
        PoseStack poseStack = new PoseStack();

        BlockQuadOutput output = (x, y, z, quad, instance) -> {
            // Always use full brightness so the preview can be seen at night and underground.
            for (int vertex = 0; vertex < VERTICES_PER_QUAD; vertex++) {
                instance.setLightCoords(vertex, LightCoordsUtil.FULL_BRIGHT);
            }

            instance.setColor(this.translucent(instance.getColor()));
            poseStack.pushPose();
            poseStack.translate(x, y, z);
            buffer.putBakedQuad(poseStack.last(), quad, instance);
            poseStack.popPose();
        };

        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            BlockPos relative = pos.subtract(this.origin);
            FluidState fluid = state.getFluidState();

            if (!fluid.isEmpty()) {
                // The fluid renderer uses positions which are relative to the chunk section.
                BlockPos section = new BlockPos(relative.getX() - (pos.getX() & 15), relative.getY() - (pos.getY() & 15), relative.getZ() - (pos.getZ() & 15));

                fluidRenderer.tesselate(level, pos, (layer, x, y, z, quad, tintColor, brightness, lightCoords) ->
                        this.addFluidFace(buffer, section.getX() + x, section.getY() + y, section.getZ() + z, quad, ARGB.scaleRGB(tintColor, brightness)),
                        state, fluid);
            }

            if (state.isAir() || state.getBlock() instanceof LiquidBlock || state.getRenderShape() != RenderShape.MODEL) {
                continue;
            }

            BlockStateModel model = this.models.get(state);

            if (StructurePreviewMesh.hasGeometry(model)) {
                blockRenderer.tesselateBlock(output, relative.getX(), relative.getY(), relative.getZ(), level, pos, state, model, state.getSeed(pos));
            } else {
                // Chests, banners and heads are not made from a block model, show their shape instead.
                this.addSimplifiedBlock(level, pos, relative, state, model.particleMaterial().sprite(), buffer);
            }
        }
    }

    private void addFluidFace(VertexConsumer buffer, float x, float y, float z, BakedQuad quad, int color) {
        // The faces of fluids don't have the material information which is needed to add them like the faces of blocks.
        for (int vertex = 0; vertex < VERTICES_PER_QUAD; vertex++) {
            Vector3fc position = quad.position(vertex);
            long uv = quad.packedUV(vertex);

            buffer.addVertex(x + position.x(), y + position.y(), z + position.z(),
                    this.translucent(color),
                    UVPair.unpackU(uv), UVPair.unpackV(uv),
                    OverlayTexture.NO_OVERLAY, LightCoordsUtil.FULL_BRIGHT,
                    0.0F, 1.0F, 0.0F);
        }
    }

    private static boolean hasGeometry(BlockStateModel model) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(42L), parts);

        for (BlockStateModelPart part : parts) {
            if (!part.getQuads(null).isEmpty()) {
                return true;
            }

            for (Direction direction : Direction.values()) {
                if (!part.getQuads(direction).isEmpty()) {
                    return true;
                }
            }
        }

        return false;
    }

    private void addSimplifiedBlock(PreviewBlockGetter level, BlockPos pos, BlockPos relative, BlockState state, TextureAtlasSprite sprite, VertexConsumer buffer) {
        for (AABB box : state.getShape(level, pos).toAabbs()) {
            for (Direction direction : Direction.values()) {
                this.addFace(buffer, relative, box, direction, sprite, level.cardinalLighting().byFace(direction));
            }
        }
    }

    private void addFace(VertexConsumer buffer, BlockPos relative, AABB box, Direction direction, TextureAtlasSprite sprite, float shade) {
        float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ;
        float x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;

        // Each face is counter-clockwise when looking at it from the outside.
        float[][] corners = switch (direction) {
            case DOWN -> new float[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}};
            case UP -> new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case NORTH -> new float[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}};
            case SOUTH -> new float[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}};
            case WEST -> new float[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}};
            case EAST -> new float[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}};
        };

        int color = this.translucent(ARGB.scaleRGB(-1, shade));

        for (float[] corner : corners) {
            float u = direction.getAxis() == Direction.Axis.X ? corner[2] : corner[0];
            float v = direction.getAxis() == Direction.Axis.Y ? corner[2] : 1.0F - corner[1];

            buffer.addVertex(relative.getX() + corner[0], relative.getY() + corner[1], relative.getZ() + corner[2],
                    color,
                    sprite.getU(Math.clamp(u, 0.0F, 1.0F)), sprite.getV(Math.clamp(v, 0.0F, 1.0F)),
                    OverlayTexture.NO_OVERLAY, LightCoordsUtil.FULL_BRIGHT,
                    direction.getStepX(), direction.getStepY(), direction.getStepZ());
        }
    }

    private int translucent(int color) {
        return ARGB.color(this.opacity * 255 / 100, ARGB.red(color), ARGB.green(color), ARGB.blue(color));
    }

    /**
     * Prepares this mesh for the current frame, this must be called before the render pass is started.
     *
     * @param viewRotation   The rotation of the camera.
     * @param cameraPosition The position of the camera.
     */
    void prepare(Matrix4f viewRotation, Vec3 cameraPosition) {
        if (this.vertexBuffer == null) {
            return;
        }

        this.updateSorting(cameraPosition);

        PreparedRenderType prepared = StructurePreviewMesh.renderType().prepare();
        Matrix4f modelView = new Matrix4f(viewRotation);

        // Move the preview slightly to the camera to avoid flickering when it overlaps blocks which are already in the world.
        RenderSystem.getProjectionType().applyLayeringTransform(modelView, 1.0F);
        modelView.translate(
                (float) (this.origin.getX() - cameraPosition.x),
                (float) (this.origin.getY() - cameraPosition.y),
                (float) (this.origin.getZ() - cameraPosition.z));

        this.preparedRenderType = new PreparedRenderType(
                "prefab_structure_preview",
                prepared.pipelineProvider(),
                RenderSystem.getDynamicUniforms().writeTransform(modelView),
                prepared.textures());
    }

    /**
     * Translucent faces have to be drawn from back to front. Sorting a large structure takes several milliseconds, so this is
     * done on another thread while the previous order is used.
     */
    private void updateSorting(Vec3 cameraPosition) {
        if (this.pendingSort != null && (this.pendingSort.isDone() || this.indexBuffer == null)) {
            ByteBuffer indices = this.pendingSort.join();
            this.pendingSort = null;

            try {
                if (this.indexBuffer != null) {
                    this.indexBuffer.close();
                }

                this.indexBuffer = RenderSystem.getDevice().createBuffer(() -> "Prefab structure preview indices", GpuBuffer.USAGE_INDEX, indices);
            } finally {
                MemoryUtil.memFree(indices);
            }
        }

        if (this.pendingSort == null
                && (this.lastSortPosition == null || this.lastSortPosition.distanceToSqr(cameraPosition) > SORT_DISTANCE_SQUARED)) {
            this.lastSortPosition = cameraPosition;

            MeshData.SortState state = this.sortState;
            int byteCount = this.indexCount * state.indexType().bytes;
            VertexSorting sorting = VertexSorting.byDistance(new Vector3f(
                    (float) (cameraPosition.x - this.origin.getX()),
                    (float) (cameraPosition.y - this.origin.getY()),
                    (float) (cameraPosition.z - this.origin.getZ())));

            this.pendingSort = CompletableFuture.supplyAsync(() -> {
                ByteBuffer indices = MemoryUtil.memAlloc(byteCount);
                state.writeSortedIndexBuffer(indices, sorting);
                return indices.flip();
            }, Util.backgroundExecutor());

            if (this.indexBuffer == null) {
                // There is no previous order to use for the first frame.
                this.updateSorting(cameraPosition);
            }
        }
    }

    /**
     * @param stage The current stage when the game uses improved transparency, otherwise null.
     */
    void draw(RenderPass renderPass, OitStage stage) {
        if (this.preparedRenderType == null || this.indexBuffer == null) {
            return;
        }

        StagedVertexBuffer.ExecuteInfo info = new StagedVertexBuffer.ExecuteInfo(
                this.vertexBuffer, this.indexBuffer, this.sortState.indexType(), 0, 0, this.indexCount, PrimitiveTopology.QUADS);

        if (stage == null) {
            this.preparedRenderType.drawFromBuffer(info, renderPass);
        } else {
            this.preparedRenderType.drawFromBufferOit(info, stage, renderPass);
        }
    }

    int getQuadCount() {
        return this.indexCount / INDICES_PER_QUAD;
    }

    @Override
    public void close() {
        if (this.pendingSort != null) {
            this.pendingSort.thenAccept(MemoryUtil::memFree);
            this.pendingSort = null;
        }

        if (this.vertexBuffer != null) {
            this.vertexBuffer.close();
            this.vertexBuffer = null;
        }

        if (this.indexBuffer != null) {
            this.indexBuffer.close();
            this.indexBuffer = null;
        }

        this.preparedRenderType = null;
    }
}
