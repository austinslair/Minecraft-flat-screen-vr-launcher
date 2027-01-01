package voxybridge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;
import net.neoforged.neoforge.client.event.*;

/** The button in the pause menu, and what follows whenever the world is opened to the network. */
final class Opener {
    private static IntegratedServer opened;
    private static int ticks;

    static void screen(ScreenEvent.Init.Post event) {
        var game = Minecraft.getInstance();
        var server = game.getSingleplayerServer();
        if (!(event.getScreen() instanceof PauseScreen) || server == null || server.isPublished()) return;
        event.addListener(Button.builder(Component.literal("Open to Bedrock"), pressed -> {
            game.setScreen(null);
            if (!server.publishServer(server.getDefaultGameType(), false, HttpUtil.getAvailablePort())) tell("The world could not be opened to your network.");
        }).bounds(event.getScreen().width - 124, 4, 120, 20).build());
    }

    static void tick(ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        var server = game.getSingleplayerServer();
        // A file named always-open in the folder bedrock opens every world by itself.
        if (server != null && !server.isPublished() && game.player != null && opened != server && ++ticks % 40 == 39
            && java.nio.file.Files.exists(game.gameDirectory.toPath().resolve("bedrock/always-open"))) server.publishServer(server.getDefaultGameType(), false, HttpUtil.getAvailablePort());
        if (server == null && opened != null) {
            opened = null;
            System.clearProperty("voxybridge.world");
        }
        if (server == null || !server.isPublished() || game.player == null) return;
        System.setProperty("voxybridge.world", game.getUser().getName() + "\n" + server.getWorldData().getLevelName() + "\n" + server.getPlayerCount() + "\n" + server.getMaxPlayers());
        if (opened == server) return;
        opened = server;
        tell("Getting ready for Bedrock players. Stay in the world, this takes up to a minute and may stutter. I will say when they can join.");
        var work = new Thread(() -> {
            try {
                Translator.open(game.gameDirectory.toPath().toAbsolutePath(), server.getPort(), Opener::tell);
                tell("Bedrock players on your network can now join. This world is in their worlds list as \"" + server.getWorldData().getLevelName() + "\".");
            } catch (Throwable error) {
                error.printStackTrace();
                Throwable cause = error;
                while (cause.getCause() != null) cause = cause.getCause();
                tell("Bedrock players cannot join: " + cause);
            }
        }, "Open to Bedrock");
        work.setDaemon(true);
        work.setPriority(Thread.MIN_PRIORITY);
        work.start();
    }

    private static void tell(String words) {
        System.out.println("Bedrock Bridge: " + words);
        var game = Minecraft.getInstance();
        game.execute(() -> { if (game.player != null) game.player.sendSystemMessage(Component.literal(words)); });
    }
}
