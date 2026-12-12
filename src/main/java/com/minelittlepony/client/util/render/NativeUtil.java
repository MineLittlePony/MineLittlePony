package com.minelittlepony.client.util.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.CommonColors;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.minelittlepony.api.pony.meta.TriggerPixel;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice.MappedView;
import com.mojang.renderpearl.api.textures.*;

import java.io.InputStream;
import java.util.Optional;
import java.util.function.Consumer;

public class NativeUtil {
    private static final Minecraft CLIENT = Minecraft.getInstance();

    public static void parseImage(Identifier resource, Consumer<TriggerPixel.Mat> consumer, Consumer<Exception> fail) {
        CLIENT.execute(() -> {
            if (!RenderSystem.isOnRenderThread()) {
                RenderSystem.queueFencedTask(() -> _parseImage(resource, consumer, fail, 0));
                return;
            }
            _parseImage(resource, consumer, fail, 0);
        });
    }

    private static void _parseImage(Identifier resource, Consumer<TriggerPixel.Mat> consumer, Consumer<Exception> fail, int attempt) {
        try {
            TextureManager textures = CLIENT.getTextureManager();

            Resource res = CLIENT.getResourceManager().getResource(resource).orElse(null);
            if (res != null) {
                try (InputStream inputStream = res.open()) {
                    try (NativeImage image = NativeImage.read(inputStream)) {
                        consumer.accept(image::getPixel);
                    }
                    return;
                }
            }

            TextureHandle loadedTexture = textures.getTexture(resource);

            readGpuTexture(loadedTexture.textureView(), loadedTexture.sampler(), consumer, fail);
        } catch (Throwable e) {
            fail.accept(new RuntimeException(e));
        }
    }

    private static void readGpuTexture(GpuTextureView textureView, GpuSampler sampler, Consumer<TriggerPixel.Mat> consumer, Consumer<Exception> fail) {
        GpuTexture texture = textureView.texture();
        final int span = texture.getFormat().blockSize();
        final int width  = texture.getWidth(0);
        final int height = texture.getHeight(0);

        final GpuBuffer gpuBuffer = RenderSystem.getDevice().createBuffer(() -> "Texture Retrieval buffer", 9, width * height * span);
        final var encoder = RenderSystem.getDevice().createCommandEncoder();
        if ((texture.usage() & GpuTexture.USAGE_COPY_SRC) == 0) {
            // Oh no! The Image doesn't have usage type copy. Whatever shall we doooo....
            // TODO: This doesn't really work (The images come out blank :/) but it's an uncommon edge case. Technically the only images that
            //       reach here which aren't caught by reading the resource are ones created by us and we can just make them readable at that stage.
            var copyableTextureCopy = RenderSystem.getDevice().createTexture("Copy of copied texture", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_RENDER_ATTACHMENT, texture.getFormat(), width, height, 1, 1);
            try (var pass = encoder.createRenderPass(() -> "Texture Copy Pass", RenderPassLayouts.COLOR_ONLY, RenderSystem.getDevice().createTextureView(copyableTextureCopy), Optional.of(new Vector4f(0, 0, 0, 0)))) {
                var pipeline = GuiPipeline.TEXTURED.pipeline();
                pass.setPipeline(
                    RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass())
                );
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DynamicTransforms", RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(RenderSystem.getModelViewStack())));
                pass.setUniform("Sampler0", textureView, sampler);

                var vertexFormat = pipeline.getVertexFormatBinding(0);

                try (var bytesBuffer = ByteBufferBuilder.exactlySized(4 * vertexFormat.getVertexSize())) {
                    BufferBuilder builder = new BufferBuilder(bytesBuffer, pipeline.getPrimitiveTopology(), pipeline.getVertexFormatBinding(0));
                    builder.addVertex(0, 0, 0).setUv(1, 1).setColor(CommonColors.WHITE);
                    builder.addVertex(width, 0, 0).setUv(0, 1).setColor(CommonColors.WHITE);
                    builder.addVertex(width, 0, height).setUv(0, 0).setColor(CommonColors.WHITE);
                    builder.addVertex(0, 0, height).setUv(1, 0).setColor(CommonColors.WHITE);

                    try (MeshData meshData = builder.buildOrThrow()) {
                        try (GpuBuffer vertexBuffer = RenderSystem.getDevice().createBuffer(() -> "Unit Vertex Buffer", 40, meshData.vertexBuffer())) {
                            pass.setVertexBuffer(0, vertexBuffer.slice());
                            pass.draw(3, 1, 0, 0);
                        }
                    }
                }
            }

            texture = copyableTextureCopy;
            fail.accept(new RuntimeException("Image is not readable"));
            return;
        }

        encoder.copyTextureToBuffer(texture, gpuBuffer, 0, 0);

        RenderSystem.queueFencedTask(() -> {
            try (MappedView readView = gpuBuffer.map(true, false)) {
                var data = readView.data();
                consumer.accept((x, y) -> {
                    int index = (x + y * width) * span;
                    return data.getInt(index);
                });
            } catch (Throwable t) {
                fail.accept(new RuntimeException(t));
            } finally {
                gpuBuffer.close();
            }
        });
    }

}
