package com.minelittlepony.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.client.renderer.rendertype.RenderSetup.OutlineProperty;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.*;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.pipeline.*;

import java.io.IOException;
import java.util.List;
import java.util.function.*;

import com.google.common.base.Suppliers;
import com.minelittlepony.client.MineLittlePony;
import com.minelittlepony.client.compat.iris.IrisApiCompat;
import com.minelittlepony.client.render.command.MagicOverlayOrderedRenderCommandQueue;
import com.minelittlepony.client.render.command.MagicOverlayRenderCommandQueue;
import com.minelittlepony.common.util.render.RenderLayerUtil;

public final class MagicGlow {
    public static RenderPipeline magicOit(final OitStage stage) {
        return RenderPipelines.dynamicPipeline(stage,
            "minelp_magic_glow",
            oitStage -> RenderPipelines.finishDynamicPipeline(
                RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                    .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                    .withBindGroupLayout(BindGroupLayouts.FOG)
                    .withVertexShader(MineLittlePony.id("core/magic"))
                    .withFragmentShader(MineLittlePony.id("core/magic"))
                    .withVertexBinding(0, DefaultVertexFormat.ENTITY)
                    .withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                    .withCull(false) /*added*/,
                "minelp_magic_glow",
                true,
                oitStage,
                nonOitBuilder -> nonOitBuilder
                    .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING)/*changed from TRANSLUCENT */)
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)),
                null, null, null, null
            )
        );
    }

    private static final Identifier NO_TEXTURE_ID = MineLittlePony.id("magic_solid");
    private static final Supplier<Identifier> EMPTY_TEXTURE = Suppliers.memoize(() -> {
        Minecraft.getInstance().getTextureManager().registerProvider(NO_TEXTURE_ID, new TextureProvider2d() {
            @Override
            public TextureContents prepareState(final ResourceManager resourceManager, final Identifier identifier) throws IOException {
                NativeImage image = new NativeImage(1, 1, false);
                image.setPixel(0, 0, CommonColors.WHITE);
                return new TextureContents(image, null);
            }
        });
        return NO_TEXTURE_ID;
    });

    private static final BiFunction<Boolean, Identifier, RenderType> TEXTURED = Util.memoize((shaders, texture) -> {
        return RenderType.create(
                "mlp_magic_glow_textured",
                RenderSetup.builder(stage ->
                        shaders ? RenderPipelines.entity(new RenderPipelines.EntityParameters(EntityRenderPipelineVariant.EYES, stage))
                                : magicOit(stage)
                    )
                    .withTexture("Sampler0", texture)
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .setOutline(OutlineProperty.NONE)
                    .sortOnUpload()
                    .createRenderSetup()
            );
    });

    public static RenderType getRenderLayer() {
        return getTextured(getDefaultTexture());
    }

    public static Identifier getDefaultTexture() {
        return EMPTY_TEXTURE.get();
    }

    public static RenderType getTextured(@Nullable Identifier texture) {
        if (texture == null) {
            texture = getDefaultTexture();
        }
        return TEXTURED.apply(IrisApiCompat.areShadersEnabled(), texture);
    }

    @SuppressWarnings("deprecation")
    public static SubmitNodeCollector getQueue(int color, SubmitNodeCollector frame, List<MagicOverlayRenderCommandQueue.Pass> passes) {
        if (frame instanceof MagicOverlayRenderCommandQueue p) {
            frame = p.unwrap();
        }
        return new MagicOverlayOrderedRenderCommandQueue(frame, layer -> {
            if (!layer.format().getElements().containsAll(DefaultVertexFormat.ENTITY.getElements())) {
                return null;
            }

            return getTextured(RenderLayerUtil.getTexture(layer).orElse(TextureAtlas.LOCATION_BLOCKS));
        }, color, passes);
    }

    public static void bootstrap() {}
}
