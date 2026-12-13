package com.minelittlepony.client.util.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.ARGB;
import net.minecraft.util.CommonColors;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.minelittlepony.api.pony.meta.TriggerPixel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice.MappedView;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.util.UncheckedAutoCloseable;

import java.io.InputStream;
import java.util.Optional;
import java.util.function.*;

public class NativeUtil {
    private static final Minecraft CLIENT = Minecraft.getInstance();

    public static void parseImage(Identifier resource, Consumer<TriggerPixel.Mat> consumer, Consumer<Throwable> fail) {
        CLIENT.execute(() -> {
            try {
                @Nullable
                Resource res = CLIENT.getResourceManager().getResource(resource).orElse(null);
                if (res != null) {
                    try (InputStream inputStream = res.open()) {
                        try (NativeImage image = NativeImage.read(inputStream)) {
                            consumer.accept(image::getPixel);
                        }
                        return;
                    }
                }

                if (!RenderSystem.isOnRenderThread()) {
                    RenderSystem.queueFencedTask(() -> readGpuTexture(CLIENT.getTextureManager().getTexture(resource), consumer, fail));
                } else {
                    readGpuTexture(CLIENT.getTextureManager().getTexture(resource), consumer, fail);
                }
            } catch (Throwable e) {
                fail.accept(e);
            }
        });
    }

    private static void readGpuTexture(TextureHandle handle, Consumer<TriggerPixel.Mat> consumer, Consumer<Throwable> fail) {
        if ((handle.textureView().texture().usage() & GpuTexture.USAGE_COPY_SRC) == 0) {
            makeTextureCopyable(handle.textureView(), handle.sampler(), texture -> {
                readTextureAsMat(texture, handle.sampler(), consumer, fail);
            });
        } else {
            readTextureAsMat(handle.textureView().texture(), handle.sampler(), consumer, fail);
        }
    }

    private static void readTextureAsMat(GpuTexture texture, GpuSampler sampler, Consumer<TriggerPixel.Mat> consumer, Consumer<Throwable> fail) {
        final int span = texture.getFormat().blockSize();
        final int width  = texture.getWidth(0);
        final int height = texture.getHeight(0);

        final var encoder = RenderSystem.getDevice().createCommandEncoder();
        final GpuBuffer gpuBuffer = RenderSystem.getDevice().createBuffer(() -> "Texture Retrieval buffer", 9, width * height * span);
        encoder.copyTextureToBuffer(texture, gpuBuffer, 0, 0);

        RenderSystem.queueFencedTask(() -> {
            try (MappedView readView = gpuBuffer.map(true, false)) {
                var data = readView.data();
                consumer.accept((x, y) -> ARGB.fromABGR(data.getInt((x + y * width) * span)));
            } catch (Throwable t) {
                fail.accept(t);
            } finally {
                gpuBuffer.close();
            }
        });
    }

    private static void makeTextureCopyable(GpuTextureView textureView, GpuSampler sampler, Consumer<GpuTexture> consumer) {
        GpuTexture texture = textureView.texture();
        final int width  = texture.getWidth(0);
        final int height = texture.getHeight(0);
        // Oh no! The Image doesn't have usage type copy. Whatever shall we doooo....

        final var encoder = RenderSystem.getDevice().createCommandEncoder();

        var outputTexture = RenderSystem.getDevice()
                .createTexture("Copy of copied texture", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_RENDER_ATTACHMENT, texture.getFormat(), width, height, 1, 1);
        try (var pass = encoder.createRenderPass(() -> "Texture Copy Pass", RenderPassLayouts.COLOR_ONLY, RenderSystem.getDevice().createTextureView(outputTexture), Optional.of(new Vector4f(0, 0, 0, 0)))) {
            var pipeline = GuiPipeline.TEXTURED.pipeline();
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(RenderSystem.getModelViewStack())));
            pass.setUniform("Sampler0", textureView, sampler);

            var vertexFormat = pipeline.getVertexFormatBinding(0);

            try (var bytesBuffer = ByteBufferBuilder.exactlySized(4 * vertexFormat.getVertexSize())) {
                BufferBuilder builder = new BufferBuilder(bytesBuffer, pipeline.getPrimitiveTopology(), vertexFormat);
                builder.addVertex(0, 0, 0).setUv(1, 1).setColor(CommonColors.WHITE);
                builder.addVertex(width, 0, 0).setUv(0, 1).setColor(CommonColors.WHITE);
                builder.addVertex(width, 0, height).setUv(0, 0).setColor(CommonColors.WHITE);
                builder.addVertex(0, 0, height).setUv(1, 0).setColor(CommonColors.WHITE);

                try (MeshData meshData = builder.buildOrThrow();
                    GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(() -> "Unit Vertex Buffer", 40, meshData.vertexBuffer())
                ) {
                    pass.setVertexBuffer(0, vertexBuffer.slice());
                    pass.draw(3, 1, 0, 0);
                }
            }
        }

        RenderSystem.queueFencedTask(() -> {
            try {
                consumer.accept(outputTexture);
            } finally {
                UncheckedAutoCloseable.safeClose(outputTexture);
            }
        });
    }
}
