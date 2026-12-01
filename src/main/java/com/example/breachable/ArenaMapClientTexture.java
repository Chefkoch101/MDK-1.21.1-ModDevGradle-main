package com.example.breachable;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Client-only reusable DynamicTexture wrapper for rendering the 64x64 tactical arena map in one draw call. */
public final class ArenaMapClientTexture {
    @Nullable
    private static DynamicTexture texture = null;
    @Nullable
    private static ResourceLocation textureId = null;
    private static int currentSize = 0;
    private static long uploadedRevision = -1L;

    private ArenaMapClientTexture() {}

    @Nullable
    public static ResourceLocation getOrUpdateTexture(ArenaMapPayload payload) {
        int size = payload.gridSize();
        long rev = ArenaMapClientState.getRevision();

        if (texture == null || textureId == null || currentSize != size) {
            if (texture != null) {
                texture.close();
            }
            texture = new DynamicTexture(size, size, false);
            textureId = Minecraft.getInstance().getTextureManager().register("breachable_arena_map", texture);
            currentSize = size;
            uploadedRevision = -1L;
        }

        if (uploadedRevision != rev) {
            NativeImage pixels = texture.getPixels();
            byte[] data = payload.rgb565();
            if (pixels != null && data.length >= size * size * 2) {
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        int idx = (y * size + x) * 2;
                        int packed = ((data[idx] & 0xFF) << 8) | (data[idx + 1] & 0xFF);
                        int r = ((packed >> 11) & 0x1F) * 255 / 31;
                        int g = ((packed >> 5) & 0x3F) * 255 / 63;
                        int b = (packed & 0x1F) * 255 / 31;
                        int abgr = (0xFF << 24) | (b << 16) | (g << 8) | r;
                        pixels.setPixelRGBA(x, y, abgr);
                    }
                }
                texture.upload();
            }
            uploadedRevision = rev;
        }

        return textureId;
    }

    public static void clear() {
        uploadedRevision = -1L;
    }
}
