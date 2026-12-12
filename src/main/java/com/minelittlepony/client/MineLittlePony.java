package com.minelittlepony.client;

import com.minelittlepony.api.config.PonyConfig;
import com.minelittlepony.api.events.ClientChannel;
import com.minelittlepony.client.model.ModelType;
import com.minelittlepony.client.model.armour.ArmourTextureResolver;
import com.minelittlepony.client.render.*;
import com.minelittlepony.common.client.gui.VisibilityMode;
import com.minelittlepony.common.client.gui.element.Button;
import com.minelittlepony.common.client.gui.sprite.TextureSprite;
import com.minelittlepony.common.event.ScreenInitCallback;
import com.minelittlepony.common.event.SkinFilterCallback;
import com.minelittlepony.common.util.GamePaths;
import com.mojang.blaze3d.platform.InputConstants;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.FriendsButton;
import net.minecraft.client.gui.components.debug.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Client Mod implementation
 */
public class MineLittlePony implements ClientModInitializer {

    private static MineLittlePony instance;

    public static final String DEFAULT_NAMESPACE = "minelittlepony";
    public static final Logger LOGGER = LogManager.getLogger("MineLittlePony");

    public static final ResourceKey<DebugScreenEntry> PONY_HITBOXES_DEBUG_HUD_ENTRY = key(ClientRegistries.DEBUG_SCREEN_ENTRY, "pony_hitboxes");
    public static final ResourceKey<DebugScreenEntry> PONY_FILLYCAM_RAYS_DEBUG_HUD_ENTRY = key(ClientRegistries.DEBUG_SCREEN_ENTRY, "pony_fillycam_rays");
    public static final ResourceKey<DebugScreenEntry> PONY_ENTITY_RENDERERS_HUD_ENTRY = key(ClientRegistries.DEBUG_SCREEN_ENTRY, "entity_renderers");
    private static final Identifier PONY_BUTTON_ICON = id("textures/gui/pony.png");

    private PonyManagerImpl ponyManager;
    private VariatedTextureSupplier variatedTextures;

    private final KeyMapping keyBinding = new KeyMapping("key.minelittlepony.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_F9, KeyMapping.Category.MISC);

    private final PonyRenderDispatcherImpl renderDispatcher = new PonyRenderDispatcherImpl();
    private final AtomicBoolean configChanged = new AtomicBoolean();

    private boolean hasHdSkins;
    private boolean hasModMenu;

    public MineLittlePony() {
        instance = this;
    }

    /**
     * Gets the global MineLP instance.
     */
    public static MineLittlePony getInstance() {
        return instance;
    }

    public static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DEFAULT_NAMESPACE, name);
    }

    public static <T> ResourceKey<T> key(ResourceKey<Registry<T>> registry, String name) {
        return ResourceKey.create(registry, id(name));
    }

    @Override
    public void onInitializeClient() {
        hasHdSkins = FabricLoader.getInstance().isModLoaded("hdskins");
        hasModMenu = FabricLoader.getInstance().isModLoaded("modmenu");

        ClientPonyConfig config = new ClientPonyConfig(GamePaths.getConfigDirectory().resolve("minelp.json"));
        ponyManager = new PonyManagerImpl(config);
        variatedTextures = new VariatedTextureSupplier();

        KeyMappingHelper.registerKeyMapping(keyBinding);
        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, PONY_HITBOXES_DEBUG_HUD_ENTRY, new DebugEntryNoop());
        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, PONY_FILLYCAM_RAYS_DEBUG_HUD_ENTRY, new DebugEntryNoop());
        Registry.register(BuiltInClientRegistries.DEBUG_SCREEN_ENTRY, PONY_ENTITY_RENDERERS_HUD_ENTRY, new PonyEntityRenderersDebugEntry());

        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(PonyManagerImpl.ID, ponyManager);
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(VariatedTextureSupplier.ID, variatedTextures);
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(ArmourTextureResolver.ID, ArmourTextureResolver.INSTANCE);

        // convert legacy pony skins
        SkinFilterCallback.EVENT.register(new LegacySkinConverter());

        // general events
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ScreenInitCallback.EVENT.register(this::onScreenInit);

        new ClientSkinsProxy();

        FabricLoader.getInstance().getEntrypoints("minelittlepony", ClientModInitializer.class).forEach(ClientModInitializer::onInitializeClient);
        config.loadRenderers();
        config.load();
        config.onChangedExternally(_ -> configChanged.set(true));

        ClientChannel.bootstrap();
        ModelType.bootstrap();
        MagicGlow.bootstrap();

        renderDispatcher.initialise(Minecraft.getInstance().getEntityRenderDispatcher(), false);
    }

    private void onTick(Minecraft client) {
        Screen currentScreen = client.gui.screen();
        if (configChanged.getAndSet(false) && currentScreen instanceof PonySettingsScreen) {
            currentScreen.init(currentScreen.width, currentScreen.height);
        }

        boolean inGame = client.level != null && client.player != null && currentScreen == null;
        boolean mainMenu = currentScreen instanceof TitleScreen;

        if (!inGame && mainMenu) {
            KeyMapping.setAll();
        }

        if ((mainMenu || inGame) && keyBinding.isDown()) {
            client.gui.setScreen(new PonySettingsScreen(client.gui.screen()));
        }
    }

    private void onScreenInit(Screen screen, ScreenInitCallback.ButtonList buttons) {
        if (screen instanceof TitleScreen) {
            VisibilityMode mode = ClientPonyConfig.getInstance().horseButton.get();
            boolean show = mode == VisibilityMode.ON || (mode == VisibilityMode.AUTO
                && !(hasHdSkins || hasModMenu
            ));

            if (show) {
                Vec3i buttonPosition = getEndOfListPlacement(screen).orElseGet(() -> getDefaultLocation(screen));

                Button button = buttons.addButton(new Button(buttonPosition.getX(), buttonPosition.getY(), 20, 20))
                    .onClick(_ -> Minecraft.getInstance().gui.setScreen(new PonySettingsScreen(screen)));
                button.getStyle()
                        .setIcon(new TextureSprite()
                                .setPosition(2, 2)
                                .setTexture(PONY_BUTTON_ICON)
                                .setTextureSize(16, 16)
                                .setSize(16, 16))
                        .setTooltip("minelp.options.title", 0, 10);
                if (buttonPosition.getZ() > 0) {
                    button.setX(buttonPosition.getX());
                    button.setY(buttonPosition.getY());
                }
            }
        }
    }

    private Optional<Vec3i> getEndOfListPlacement(Screen screen) {
        return screen.children().stream()
                .filter(child -> child instanceof FriendsButton).map(FriendsButton.class::cast)
                .findFirst()
                .map(friendsButton -> {
            var friendButtons = screen.children().stream()
                    .filter(i -> i instanceof AbstractButton sib
                            && sib.getWidth() == friendsButton.getWidth()
                            && sib.getHeight() == friendsButton.getHeight()
                            && sib.getY() == friendsButton.getY())
                    .map(AbstractButton.class::cast)
                    .map(button -> {
                        button.setX(button.getX() - 10);
                        return button;
                    })
                    .sorted(Comparator.comparing(AbstractButton::getX))
                    .toList();

            return new Vec3i(friendButtons.getLast().getRight() + 5, friendsButton.getY(), 0);
        });
    }

    private Vec3i getDefaultLocation(Screen screen) {
        int y = hasHdSkins ? 75 : 50;
        return new Vec3i(screen.width - 50, screen.height - y, 99);
    }

    public PonyManagerImpl getManager() {
        return ponyManager;
    }

    public VariatedTextureSupplier getVariatedTextures() {
        return variatedTextures;
    }

    /**
     * Gets the static pony render manager responsible for all entity renderers.
     */
    public PonyRenderDispatcherImpl getRenderDispatcher() {
        return renderDispatcher;
    }

    private static final class ClientPonyConfig extends PonyConfig {
        public ClientPonyConfig(Path path) {
            super(path);
            disablePonifiedArmour.onChanged(_ -> ArmourTextureResolver.INSTANCE.invalidate());
        }

        public void loadRenderers() {
            MobRenderers.REGISTRY.values().forEach(r -> value("entities", r.name(), true));
        }

        @Override
        public void save() {
            super.save();
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                player.refreshDimensions();
            }
        }
    }
}

