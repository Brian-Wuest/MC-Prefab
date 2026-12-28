package com.prefab.fabric.mixins;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.prefab.structures.render.StructureRenderHandler;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the translucent blocks of the structure preview when the game doesn't use improved transparency.
 * <p>
 * The event from Fabric API can't be used for this. Iris replaces the render pass when a shader pack is active but the event
 * still provides the previous one, which is already closed.
 */
@Mixin(LevelRenderer.class)
public class TranslucentPreviewMixin {
    @Inject(method = "executeClassicTransparency",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup"))
    private void prefab$drawTranslucentPreview(ChunkSectionsToRender chunkSectionsToRender,
                                               ChunkSectionsToRender.ImprovedFogTextures improvedFogTextures,
                                               FeatureRenderDispatcher.PreparedFrame featureFrame,
                                               RenderPass renderPass,
                                               boolean hasWaterMask,
                                               CallbackInfo ci) {
        StructureRenderHandler.drawTranslucentPreview(renderPass, null);
    }
}
