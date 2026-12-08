package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.server.MinecraftServer;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Opening a test world, waiting on its server and reading the client's frame, which 26.2 spells differently. */
final class Worlds {
    /** The view and simulation distance, in chunks, of every dedicated server, matching the client's. */
    static final String SERVER_CHUNKS = "5";

    private Worlds() {
    }

    static void waitForChunks(TestSingleplayerContext world) {
        //? if >=26.2 {
        waitForChunks(world.getConnection());
        //?} else {
        /*world.getClientLevel().waitForChunksRender();
        *///?}
    }

    /** The toasts the client is showing, which 26.2 moved onto its heads-up display. */
    static net.minecraft.client.gui.components.toasts.ToastManager toasts(Minecraft client) {
        //? if >=26.2 {
        return client.gui.toastManager();
        //?} else {
        /*return client.getToastManager();
        *///?}
    }

    static net.minecraft.client.gui.screens.Screen screen(Minecraft client) {
        //? if >=26.2 {
        return client.gui.screen();
        //?} else {
        /*return client.screen;
        *///?}
    }

    /** What covers the screen while resources reload, or null. */
    static net.minecraft.client.gui.screens.Overlay overlay(Minecraft client) {
        //? if >=26.2 {
        return client.gui.overlay();
        //?} else {
        /*return client.getOverlay();
        *///?}
    }

    /**
     * Starts connecting to a dedicated server the way {@code connect()} does, without waiting for a
     * world, for a test about a join that never reaches one or that is cut off on the way.
     */
    static void startConnecting(ClientGameTestContext context, TestServerContext server) {
        String address = "127.0.0.1:" + server.computeOnServer(MinecraftServer::getPort);
        context.runOnClient(client -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(screen(client),
            client, net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(address),
            new net.minecraft.client.multiplayer.ServerData("test", address,
                net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null));
    }

    /** The camera the client draws its frames from. */
    static Camera camera(Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.mainCamera();
        //?} else {
        /*return client.gameRenderer.getMainCamera();
        *///?}
    }

    /** What the client's camera is in, as far as fog is concerned. 26.4 renamed the question. */
    static net.minecraft.world.level.material.FogType cameraMedium(Minecraft client) {
        //? if >=26.4 {
        /*return camera(client).getFogType();
        *///?} else {
        return camera(client).getFluidInCamera();
        //?}
    }

    /** The fog the client's last frame was drawn with. */
    static FogData fog(Minecraft client) {
        return frameCamera(client).fogData;
    }

    /** The lightmap the last frame was drawn with. */
    static net.minecraft.client.renderer.state.LightmapRenderState lightmap(Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.gameRenderState().lightmapRenderState;
        //?} else {
        /*return client.gameRenderer.getGameRenderState().lightmapRenderState;
        *///?}
    }

    /** The camera the last frame was drawn from, as the game handed it to the renderer. */
    static net.minecraft.client.renderer.state.level.CameraRenderState frameCamera(Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        //?} else {
        /*return client.gameRenderer.getGameRenderState().levelRenderState.cameraRenderState;
        *///?}
    }

    /**
     * Turns Fabulous graphics on or off. Iris, which every development run carries, turns them off
     * again on every reload while its shaders are enabled, a shader pack chosen or not, so its
     * shaders are disabled while Fabulous graphics are on and enabled again with them off.
     */
    static void fabulous(ClientGameTestContext context, boolean on) {
        context.runOnClient(client -> {
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris")) {
                try {
                    Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Object config = api.getMethod("getConfig").invoke(api.getMethod("getInstance").invoke(null));
                    config.getClass().getMethod("setShadersEnabledAndApply", boolean.class).invoke(config, !on);
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError("Iris's configuration could not be reached.", failure);
                }
            }
            client.options.improvedTransparency().set(on);
        });
        context.waitTicks(2);
        Assert.that(context.computeOnClient(client -> client.options.improvedTransparency().get()) == on,
            () -> "Fabulous graphics were set " + (on ? "on" : "off") + " and did not stay so.");
    }

    /** The same wait for a client connected to a dedicated server. */
    static void waitForChunks(TestServerConnection connection) {
        //? if >=26.2 {
        connection.waitForChunksRender();
        //?} else {
        /*connection.getClientLevel().waitForChunksRender();
        *///?}
    }

    /** Waits a tick at a time until the server answers yes, and fails once the ticks run out. */
    static void waitForServer(ClientGameTestContext context, TestServerContext server,
        Predicate<MinecraftServer> holds, int ticks, String failure) {
        waitForServer(context, server, holds, ticks, minecraft -> failure);
    }

    /** The failure is worded once the wait is over, so it can name what the server holds by then. */
    static void waitForServer(ClientGameTestContext context, TestServerContext server,
        Predicate<MinecraftServer> holds, int ticks, Function<MinecraftServer, String> failure) {
        for (int tick = 0; tick < ticks; tick++) {
            if (server.computeOnServer(holds::test)) return;
            context.waitTick();
        }
        throw new AssertionError(server.computeOnServer(failure::apply));
    }

    /** The same on the client, with the failure worded once the wait is over so it names what was found. */
    static void waitForClient(ClientGameTestContext context, Predicate<Minecraft> holds, int ticks,
        Supplier<String> failure) {
        for (int tick = 0; tick < ticks; tick++) {
            if (context.computeOnClient(holds::test)) return;
            context.waitTick();
        }
        throw new AssertionError(context.computeOnClient(client -> failure.get()));
    }

    /** Everything a command typed into the server console sends back, joined into one line. */
    static String said(TestServerContext server, String command) {
        return server.computeOnServer(minecraft -> {
            java.util.List<String> lines = new java.util.ArrayList<>();
            net.minecraft.commands.CommandSource listener = new net.minecraft.commands.CommandSource() {
                @Override
                public void sendSystemMessage(net.minecraft.network.chat.Component message) {
                    lines.add(message.getString());
                }

                @Override
                public boolean acceptsSuccess() {
                    return true;
                }

                @Override
                public boolean acceptsFailure() {
                    return true;
                }

                @Override
                public boolean shouldInformAdmins() {
                    return false;
                }
            };
            minecraft.getCommands().performPrefixedCommand(minecraft.createCommandSourceStack().withSource(listener),
                command);
            return String.join(" ", lines);
        });
    }

    /**
     * A dedicated server on a port nothing else holds, because two checkouts running their client
     * game tests at once would otherwise both ask for the default one and the second could not bind.
     */
    static net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext server(
        ClientGameTestContext context) {
        return server(context, new java.util.Properties());
    }

    /** The same, with the `server.properties` settings a test names; a port it names is kept. */
    static net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext server(
        ClientGameTestContext context, java.util.Properties properties) {
        properties.putIfAbsent("server-port", String.valueOf(freePort()));
        properties.putIfAbsent("view-distance", SERVER_CHUNKS);
        properties.putIfAbsent("simulation-distance", SERVER_CHUNKS);
        return context.worldBuilder().createServer(properties);
    }

    /** A dedicated server on the given port, for a test that needs a second server at the address of the first. */
    static net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext server(
        ClientGameTestContext context, int port) {
        java.util.Properties properties = new java.util.Properties();
        properties.setProperty("server-port", String.valueOf(port));
        return server(context, properties);
    }

    static int freePort() {
        try (java.net.ServerSocket probe = new java.net.ServerSocket(0, 0,
            java.net.InetAddress.getByName("127.0.0.1"))) {
            return probe.getLocalPort();
        } catch (java.io.IOException unavailable) {
            throw new AssertionError("No free port for a dedicated server: " + unavailable.getMessage());
        }
    }
}
