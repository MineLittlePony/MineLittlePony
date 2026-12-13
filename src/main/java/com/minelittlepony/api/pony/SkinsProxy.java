package com.minelittlepony.api.pony;

import java.util.*;
import java.util.concurrent.TimeUnit;

import net.minecraft.entity.Entity;
import net.minecraft.entity.PlayerLikeEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import com.google.common.cache.*;
import com.minelittlepony.server.MineLittlePonyServer;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTextures;

/**
 * Proxy handler for getting player skin data from HDSkins
 */
public class SkinsProxy {
    private static final Logger LOGGER = LogManager.getLogger("MineLittlePony/SkinsProxy");
    private static SkinsProxy INSTANCE = new SkinsProxy();

    private final LoadingCache<GameProfile, GameProfile> profileCache = CacheBuilder.newBuilder()
            .expireAfterAccess(30, TimeUnit.SECONDS)
            .build(CacheLoader.from(profile -> {
                var result = MineLittlePonyServer.getServer().getApiServices().sessionService().fetchProfile(profile.id(), false);
                return result == null ? profile : result.profile();
            }));

    public static SkinsProxy getInstance() {
        return INSTANCE;
    }

    protected SkinsProxy() {
        if (INSTANCE == null || INSTANCE.priority() < priority()) {
            LOGGER.info("Registering skins proxy: {} -> {}", INSTANCE == null ? "none" : INSTANCE.getClass().getName(), getClass().getName());
            INSTANCE = this;
        }
    }

    protected int priority() {
        return -1;
    }

    @Nullable
    public Identifier getSkinTexture(@Nullable GameProfile profile) {
        if (profile == null) {
            return null;
        }

        MinecraftServer server = MineLittlePonyServer.getServer();
        if (server != null) {
            profile = profileCache.getUnchecked(profile);

            MinecraftProfileTextures textures = server.getApiServices().sessionService().getTextures(profile);

            if (textures != MinecraftProfileTextures.EMPTY) {
                return Identifier.of(textures.skin().getUrl());
            }
        }
        return null;
    }

    public Optional<Identifier> getSkin(Identifier skinTypeId, PlayerLikeEntity player) {
        return Optional.empty();
    }

    public Set<Identifier> getAvailableSkins(Entity entity) {
        return Set.of();
    }
}
