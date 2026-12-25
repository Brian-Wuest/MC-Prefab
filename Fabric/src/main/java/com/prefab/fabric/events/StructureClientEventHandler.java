package com.prefab.fabric.events;

import com.prefab.structures.render.StructureRenderHandler;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.InteractionResult;

/**
 * @author WuestMan
 */
public final class StructureClientEventHandler {

    public static void registerStructureClientSideEvents() {

        StructureClientEventHandler.registerPlayerUseItemEvent();

        StructureClientEventHandler.registerPreviewRenderEvents();
    }

    /**
     * Draws the translucent blocks of the structure preview.
     */
    public static void registerPreviewRenderEvents() {
        LevelRenderEvents.BEFORE_RENDER_PASS.register(context -> {
            CameraRenderState camera = context.levelState().cameraRenderState;
            StructureRenderHandler.prepareTranslucentPreview(camera.viewRotationMatrix, camera.pos);
        });

        LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(context ->
                StructureRenderHandler.drawTranslucentPreview(context.renderPass(), context.oitStage()));
    }

    public static void registerPlayerUseItemEvent() {
        StructureClientEventHandler.onPlayerUseBlock();
    }

    /**
     * The player right-click block event. This is used to stop the structure rendering for the preview.
     */
    public static void onPlayerUseBlock() {
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (StructureRenderHandler.currentStructure != null && player == Minecraft.getInstance().player) {
                StructureRenderHandler.setStructure(null, null);

                return InteractionResult.FAIL;
            }

            return InteractionResult.PASS;
        });
    }
}
