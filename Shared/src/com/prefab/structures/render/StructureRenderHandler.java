package com.prefab.structures.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.text2speech.Narrator;
import com.prefab.ClientModRegistryBase;
import com.prefab.PrefabBase;
import com.prefab.blocks.BlockStructureScanner;
import com.prefab.config.ModConfiguration;
import com.prefab.config.StructureScannerConfig;
import com.prefab.gui.GuiLangKeys;
import com.prefab.structures.base.BuildClear;
import com.prefab.structures.base.BuildShape;
import com.prefab.structures.base.Structure;
import com.prefab.structures.config.StructureConfiguration;
import me.shedaniel.autoconfig.AutoConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

@SuppressWarnings({"WeakerAccess", "ConstantConditions"})
public class StructureRenderHandler {
    // player's overlapping on structures and other things.
    public static StructureConfiguration currentConfiguration;
    public static Structure currentStructure;
    public static boolean showedMessage = false;
    private static int dimension;
    private static Minecraft mcInstance;
    private static final int YELLOW = ARGB.color(255, 255, 255, 0);
    private static StructurePreviewMesh previewMesh;
    private static boolean previewChanged = false;
    private static boolean previewMeshVisible = false;

    /**
     * Resets the structure to show in the world.
     *
     * @param structure     The structure to show in the world, pass null to clear out the client.
     * @param configuration The configuration for this structure.
     */
    public static void setStructure(Structure structure, StructureConfiguration configuration) {
        StructureRenderHandler.currentStructure = structure;
        StructureRenderHandler.currentConfiguration = configuration;
        StructureRenderHandler.showedMessage = false;
        StructureRenderHandler.previewChanged = true;
        StructureRenderHandler.mcInstance = Minecraft.getInstance();

        if (StructureRenderHandler.mcInstance.level != null) {
            StructureRenderHandler.dimension = StructureRenderHandler.mcInstance.level.dimensionType().logicalHeight();
        }
    }

    /**
     * Creates the translucent blocks of the preview again for the next frame.
     */
    public static void invalidateTranslucentPreview() {
        StructureRenderHandler.previewChanged = true;
    }

    /**
     * Prepares the translucent blocks of the preview. This must be called each frame before the main render pass is started.
     *
     * @param viewRotation   The rotation of the camera.
     * @param cameraPosition The position of the camera.
     */
    public static void prepareTranslucentPreview(Matrix4f viewRotation, Vec3 cameraPosition) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ModConfiguration clientConfiguration = AutoConfig.getConfigHolder(ModConfiguration.class).getConfig();
        int opacity = clientConfiguration.previewOpacity;
        StructureRenderHandler.previewMeshVisible = false;

        if (StructureRenderHandler.previewChanged
                || (StructureRenderHandler.previewMesh != null && !StructureRenderHandler.previewMesh.isValid(opacity))) {
            if (StructureRenderHandler.previewMesh != null) {
                StructureRenderHandler.previewMesh.close();
                StructureRenderHandler.previewMesh = null;
            }
        }

        if (StructureRenderHandler.currentStructure == null
                || StructureRenderHandler.currentConfiguration == null
                || player == null
                || player.isCrouching()
                || StructureRenderHandler.dimension != player.level().dimensionType().logicalHeight()
                || !PrefabBase.serverConfiguration.enableStructurePreview
                || !clientConfiguration.showBlocksInPreview) {
            return;
        }

        try {
            if (StructureRenderHandler.previewMesh == null) {
                StructureRenderHandler.previewChanged = false;
                StructureRenderHandler.previewMesh = new StructurePreviewMesh(
                        minecraft.level,
                        StructureRenderHandler.currentConfiguration.pos,
                        StructureRenderHandler.currentStructure.getPreviewBlocks(StructureRenderHandler.currentConfiguration, minecraft.level, player),
                        opacity);
            }

            StructureRenderHandler.previewMesh.prepare(viewRotation, cameraPosition);
            StructureRenderHandler.previewMeshVisible = true;
        } catch (Exception ex) {
            PrefabBase.logger.error("Error while preparing the blocks of the structure preview.", ex);

            // Only show the outline for this structure, otherwise this would fail again for each frame.
            StructureRenderHandler.previewMesh = StructurePreviewMesh.empty(opacity);
        }
    }

    /**
     * Draws the translucent blocks of the preview.
     *
     * @param renderPass The current render pass.
     * @param stage      The current stage when the game uses improved transparency, otherwise null.
     */
    public static void drawTranslucentPreview(RenderPass renderPass, OitStage stage) {
        if (StructureRenderHandler.previewMeshVisible && StructureRenderHandler.previewMesh != null) {
            StructureRenderHandler.previewMesh.draw(renderPass, stage);
        }
    }

    public static void renderStructureStartPositionBox(Level worldIn, PoseStack matrixStack,
                                                       float cameraX, float cameraY, float cameraZ) {
        if (StructureRenderHandler.currentStructure != null
                && StructureRenderHandler.dimension == Minecraft.getInstance().player.level().dimensionType().logicalHeight()
                && StructureRenderHandler.currentConfiguration != null
                && PrefabBase.serverConfiguration.enableStructurePreview) {
            BlockPos originalPos = StructureRenderHandler.currentConfiguration.pos.above();

            float blockXOffset = originalPos.getX();
            float blockZOffset = originalPos.getZ();
            float blockStartYOffset = originalPos.getY();

            StructureRenderHandler.drawBox(
                    matrixStack,
                    blockXOffset,
                    blockZOffset,
                    blockStartYOffset,
                    cameraX,
                    cameraY,
                    cameraZ,
                    1,
                    1,
                    1);
        }
    }

    public static void drawBox(
            PoseStack matrixStack,
            float blockXOffset,
            float blockZOffset,
            float blockStartYOffset,
            float cameraX, float cameraY, float cameraZ,
            int xLength, int zLength, int height) {
        StructureRenderHandler.drawBox(matrixStack, blockXOffset, blockZOffset, blockStartYOffset,
                cameraX, cameraY, cameraZ, xLength, zLength, height, 1.0F, 1.0F, 0.0F, 1.0F, 2.0);
    }

    public static void drawBox(
            PoseStack matrixStack,
            float blockXOffset,
            float blockZOffset,
            float blockStartYOffset,
            float cameraX, float cameraY, float cameraZ,
            int xLength, int zLength, int height,
            float r, float g, float b, float a,
            double lineThickness) {

        Matrix4f matrix4f = matrixStack.last().pose();

        if (r <= -1.0F || r > 1.0F) {
            r = 1.0F;
        }

        if (g <= -1.0F || g > 1.0F) {
            g = 1.0F;
        }

        if (b <= -1.0F || b > 1.0F) {
            b = 0.0F;
        }

        if (a <= -1.0F || a > 1.0F) {
            a = 1.0F;
        }

        float translatedYEnd = (blockStartYOffset + height);
        int color = YELLOW;

        // Draw the verticals of the box.
        Gizmos.line(new Vec3(blockXOffset, blockStartYOffset, blockZOffset),
                new Vec3(blockXOffset, translatedYEnd, blockZOffset), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset),
                new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset), color);

        Gizmos.line(new Vec3(blockXOffset, blockStartYOffset, blockZOffset + zLength),
                new Vec3(blockXOffset, translatedYEnd, blockZOffset + zLength), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset + zLength),
                new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset + zLength), color);

        // Draw bottom horizontals.

        Gizmos.line(new Vec3(blockXOffset, blockStartYOffset, blockZOffset),
                new Vec3(blockXOffset, blockStartYOffset, blockZOffset + zLength), color);

        Gizmos.line(new Vec3(blockXOffset, blockStartYOffset, blockZOffset),
                new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset),
                new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset + zLength), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, blockStartYOffset, blockZOffset + zLength),
                new Vec3(blockXOffset, blockStartYOffset, blockZOffset + zLength), color);

        // Draw top horizontals

        Gizmos.line(new Vec3(blockXOffset, translatedYEnd, blockZOffset),
                new Vec3(blockXOffset, translatedYEnd, blockZOffset + zLength), color);

        Gizmos.line(new Vec3(blockXOffset, translatedYEnd, blockZOffset),
                new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset),
                new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset + zLength), color);

        Gizmos.line(new Vec3(blockXOffset + xLength, translatedYEnd, blockZOffset + zLength),
                new Vec3(blockXOffset, translatedYEnd, blockZOffset + zLength), color);
    }

    public static void renderScanningBoxes(PoseStack matrixStack,
                                           float cameraX, float cameraY, float cameraZ) {
        for (int i = 0; i < ClientModRegistryBase.structureScanners.size(); i++) {
            StructureScannerConfig config = ClientModRegistryBase.structureScanners.get(i);

            BlockPos pos = config.blockPos;
            boolean removeConfig = pos == null;

            // Make sure the block exists in the world at the block pos.
            if (pos != null) {
                removeConfig = !(Minecraft.getInstance().level.getBlockState(pos.relative(Direction.UP)).getBlock() instanceof BlockStructureScanner);
            }

            if (removeConfig) {
                ClientModRegistryBase.structureScanners.remove(i);
                i--;
                continue;
            }

            Direction leftDirection = config.direction.getCounterClockWise();

            BlockPos startingPosition = config.blockPos
                    .relative(leftDirection, config.blocksToTheLeft)
                    .relative(Direction.DOWN, config.blocksDown)
                    .relative(config.direction, config.blocksParallel);

            int xLength = config.blocksWide;
            int zLength = config.blocksLong;

            switch (config.direction) {
                case Direction.NORTH: {
                    zLength = -zLength;
                    startingPosition = startingPosition.relative(config.direction.getOpposite());
                    break;
                }

                case Direction.EAST: {
                    int tempWidth = xLength;
                    xLength = zLength;
                    zLength = tempWidth;
                    break;
                }

                case Direction.SOUTH: {
                    xLength = -xLength;
                    startingPosition = startingPosition.relative(config.direction.getCounterClockWise());
                    break;
                }

                case Direction.WEST: {
                    int tempLength = zLength;
                    zLength = -xLength;
                    xLength = -tempLength;

                    startingPosition = startingPosition.relative(config.direction.getOpposite());
                    startingPosition = startingPosition.relative(config.direction.getCounterClockWise());
                    break;
                }
            }

            StructureRenderHandler.drawBox(
                    matrixStack,
                    startingPosition.getX(),
                    startingPosition.getZ(),
                    startingPosition.getY(),
                    cameraX,
                    cameraY,
                    cameraZ,
                    xLength,
                    zLength,
                    config.blocksTall);
        }
    }

    public static void renderDynamicallySizedOutlineBox(PoseStack matrixStack,
                                                        float cameraX, float cameraY, float cameraZ,
                                                        BlockPos startingPosition,
                                                        int blocksWide,
                                                        int blocksLong,
                                                        int blocksHigh,
                                                        Direction facing,
                                                        float r,
                                                        float g,
                                                        float b,
                                                        float a) {

        int xLength = blocksWide;
        int zLength = blocksLong;

        switch (facing) {
            case Direction.NORTH: {
                zLength = -zLength;
                startingPosition = startingPosition.relative(facing.getOpposite());
                break;
            }

            case Direction.EAST: {
                int tempWidth = xLength;
                xLength = zLength;
                zLength = tempWidth;
                break;
            }

            case Direction.SOUTH: {
                xLength = -xLength;
                startingPosition = startingPosition.relative(facing.getCounterClockWise());
                break;
            }

            case Direction.WEST: {
                int tempLength = zLength;
                zLength = -xLength;
                xLength = -tempLength;

                startingPosition = startingPosition.relative(facing.getOpposite());
                startingPosition = startingPosition.relative(facing.getCounterClockWise());
                break;
            }
        }

        StructureRenderHandler.drawBox(
                matrixStack,
                startingPosition.getX(),
                startingPosition.getZ(),
                startingPosition.getY(),
                cameraX,
                cameraY,
                cameraZ,
                xLength,
                zLength,
                blocksHigh,
                r,
                g,
                b,
                a,
                2.5);

    }

    public static void renderPreview(Player player,
                                     PoseStack matrixStack,
                                     float cameraX, float cameraY, float cameraZ) {
        if (StructureRenderHandler.currentStructure != null
                && StructureRenderHandler.dimension == player.level().dimensionType().logicalHeight()
                && StructureRenderHandler.currentConfiguration != null
                && PrefabBase.serverConfiguration.enableStructurePreview) {
            try {
                BlockPos originalPos = StructureRenderHandler.currentConfiguration.pos;
                Structure structure = StructureRenderHandler.currentStructure;
                StructureConfiguration configuration = StructureRenderHandler.currentConfiguration;
                Direction originalFacing = configuration.houseFacing;
                BuildClear buildClear = structure.getClearSpace();
                BuildShape buildShape = buildClear.getShape();

                BlockPos startBlockPos = buildClear.getStartingPosition()
                        .getRelativePosition(originalPos, buildShape.getDirection(), originalFacing);

                StructureRenderHandler.renderDynamicallySizedOutlineBox(
                        matrixStack,
                        cameraX,
                        cameraY,
                        cameraZ,
                        startBlockPos,
                        buildShape.getWidth(),
                        buildShape.getLength(),
                        buildShape.getHeight(),
                        originalFacing.getOpposite(),
                        1.0F,
                        1.0F,
                        0.0F,
                        1.0F);

                if (!StructureRenderHandler.showedMessage) {
                    Narrator.getNarrator().clear();

                    MutableComponent message = Component.translatable(GuiLangKeys.GUI_PREVIEW_NOTICE);
                    message.setStyle(Style.EMPTY.withColor(ChatFormatting.GREEN));

                    StructureRenderHandler.mcInstance.gui.hud.getChat().addClientSystemMessage(message);

                    message = Component.translatable(GuiLangKeys.GUI_BLOCK_CLICKED);
                    message.setStyle(Style.EMPTY.withColor(ChatFormatting.YELLOW));
                    StructureRenderHandler.mcInstance.gui.hud.getChat().addClientSystemMessage(message);

                    StructureRenderHandler.showedMessage = true;
                }
            } catch (Exception ex) {
                PrefabBase.logger.error("Error during structure preview rendering.", ex);
            }
        }
    }
}