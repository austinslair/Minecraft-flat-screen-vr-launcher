package opentobedrock;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer.MultiplayerScope;
import net.minecraft.util.HttpUtil;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.platform.mod.GeyserModBootstrap;
import org.geysermc.geyser.shaded.org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OpenToBedrock implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Open to Bedrock");

    private BedrockLan lan;
    /** Whether this world's opening was dealt with, so that a failure is reported once and not every tick. */
    private boolean handled;

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((minecraft, screen, width, height) -> {
            if (screen instanceof PauseScreen pause && pause.showsPauseMenu() && minecraft.getSingleplayerServer() != null) {
                Screens.getWidgets(screen).add(button(minecraft, width));
            }
        });
        // Watching the world, rather than only the button, also covers Minecraft's own LAN option and /publish.
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> stopLan());
    }

    private Button button(Minecraft minecraft, int screenWidth) {
        String key = "open_to_bedrock.button." + (minecraft.getSingleplayerServer().isPublished() ? "close" : "open");
        return Button.builder(Component.translatable(key), pressed -> toggle(minecraft))
            .tooltip(Component.translatable(key + ".tooltip"))
            .bounds(screenWidth - 124, 4, 120, 20)
            .build();
    }

    private void toggle(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return;
        }
        minecraft.gui.setScreen(null);
        if (server.isPublished()) {
            server.unpublishServer();
        } else if (!server.publishServer(MultiplayerScope.LAN, false, HttpUtil.getAvailablePort())) {
            tell(minecraft, Component.translatable("open_to_bedrock.failed.publish"));
        }
    }

    private void tick(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null || !server.isRunning()) {
            // Geyser stops by itself when the world closes.
            stopLan();
            handled = false;
        } else if (!server.isPublished()) {
            if (handled) {
                handled = false;
                stopLan();
                // Geyser does not notice that a world which is still being played was closed to others.
                GeyserModBootstrap.getInstance().onGeyserDisable();
                tell(minecraft, Component.translatable("open_to_bedrock.stopped"));
            }
        } else if (!handled && minecraft.player != null) {
            handled = true;
            startLan(minecraft, describe(minecraft, server));
        } else if (lan != null) {
            lan.update(describe(minecraft, server));
        }
    }

    private void startLan(Minecraft minecraft, LanWorld world) {
        GeyserImpl geyser = GeyserImpl.getInstance();
        if (geyser == null || !geyser.isEnabled()) {
            tell(minecraft, Component.translatable("open_to_bedrock.failed.geyser"));
            return;
        }
        if (!canCheckLogins()) {
            tell(minecraft, Component.translatable("open_to_bedrock.failed.login"));
            return;
        }
        BedrockLan starting = new BedrockLan(world);
        try {
            starting.start(geyser);
        } catch (Exception e) {
            LOGGER.error("Could not show this world to Bedrock players", e);
            tell(minecraft, Component.translatable("open_to_bedrock.failed.port"));
            return;
        }
        lan = starting;
        LOGGER.info("Showing \"{}\" to Bedrock players on this network", world.name());
        tell(minecraft, Component.translatable("open_to_bedrock.started", world.name()));
    }

    /**
     * Geyser needs Minecraft's login service to start. Without it, it shuts down but still counts as enabled.
     * The class below loads that service once; after a failure it stays broken until the game restarts.
     */
    private static boolean canCheckLogins() {
        try {
            EncryptionUtils.getMojangPublicKey();
            return true;
        } catch (AssertionError | LinkageError e) {
            LOGGER.error("Minecraft's login service could not be reached", e);
            return false;
        }
    }

    private void stopLan() {
        if (lan != null) {
            lan.stop();
            lan = null;
        }
    }

    private static LanWorld describe(Minecraft minecraft, IntegratedServer server) {
        return new LanWorld(
            minecraft.getUser().getName(),
            server.getWorldData().getLevelName(),
            server.getPlayerCount(),
            server.getMaxPlayers(),
            server.isHardcore());
    }

    private static void tell(Minecraft minecraft, Component message) {
        if (minecraft.player != null) {
            minecraft.player.sendSystemMessage(message);
        }
    }
}
