package dev.endcitywp;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

/**
 * /endcities seed <seed>                 remember the world seed (auto-detected in singleplayer)
 * /endcities scan [radius] [show]        End Cities with an End Ship (elytra); map shows only the nearest [show] (default 50)
 * /endcities scanall [radius] [show]     every End City
 * /endcities show <n>                    change how many are on the map
 * /endcities visited                     how many you've been to; /endcities resetvisited starts over
 * /endcities clear                       remove the waypoints this mod added
 */
public class EndCityWaypointsClient implements ClientModInitializer {
    private static final int DEFAULT_RADIUS = 50_000;
    private static final int DEFAULT_SHOW = 50;      // waypoints on the map at once
    private static final int KEEP_MAX = 20_000;     // spots remembered in the background
    private static final int WAYPOINT_Y = 75;
    private static final int WAYPOINT_COLOR = 5; // Xaero colour index: purple

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> register(dispatcher));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private int tickCounter = 0;

    /** Once a second: if you're in the End near a listed spot, mark it visited and turn its waypoint green. */
    private void onTick(Minecraft mc) {
        if (++tickCounter < 20) return;
        tickCounter = 0;
        if (mc.player == null || mc.level == null || !mc.level.dimension().equals(Level.END)) return;
        String container = container();
        List<EndCityFinder.City> fresh = VisitedTracker.check(container, mc.player.getX(), mc.player.getZ());
        if (fresh.isEmpty()) return;

        String label = VisitedTracker.label();
        List<EndCityFinder.City> visible = VisitedTracker.nearestUnvisited(mc.player.getX(), mc.player.getZ());
        Set<Long> none = Set.of();
        String err = XaeroLive.add(visible, WAYPOINT_Y, WAYPOINT_COLOR, label, none);
        if (err != null) {
            try {
                XaeroWaypointWriter.write(XaeroWaypointWriter.fileFor(FabricLoader.getInstance().getGameDir(), container),
                        visible, WAYPOINT_Y, WAYPOINT_COLOR, label, none);
            } catch (Exception ignored) {
            }
        }
        EndCityFinder.City c = fresh.get(0);
        mc.player.displayClientMessage(Component.literal("Visited " + label + " at " + c.x() + ", " + c.z()
                + "  (" + VisitedTracker.visitedCount() + "/" + VisitedTracker.total() + " visited)"), false);
    }

    private void register(CommandDispatcher<FabricClientCommandSource> d) {
        LiteralArgumentBuilder<FabricClientCommandSource> root = LiteralArgumentBuilder.literal("endcities");

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("seed")
                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("seed", StringArgumentType.greedyString())
                        .executes(ctx -> {
                            long seed = parseSeed(StringArgumentType.getString(ctx, "seed"));
                            saveSeed(container(), seed);
                            msg(ctx.getSource(), "Seed saved: " + seed + ". Now run /endcities scan");
                            return 1;
                        })));

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("scan")
                .executes(ctx -> scan(ctx.getSource(), DEFAULT_RADIUS, DEFAULT_SHOW, true))
                .then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument("radius", IntegerArgumentType.integer(100, 200_000))
                        .executes(ctx -> scan(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius"), DEFAULT_SHOW, true))
                        .then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument("show", IntegerArgumentType.integer(1, 2_000))
                                .executes(ctx -> scan(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "radius"),
                                        IntegerArgumentType.getInteger(ctx, "show"), true)))));

        // same thing but every End City, with or without a ship
        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("scanall")
                .executes(ctx -> scan(ctx.getSource(), DEFAULT_RADIUS, DEFAULT_SHOW, false))
                .then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument("radius", IntegerArgumentType.integer(100, 200_000))
                        .executes(ctx -> scan(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius"), DEFAULT_SHOW, false))
                        .then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument("show", IntegerArgumentType.integer(1, 2_000))
                                .executes(ctx -> scan(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "radius"),
                                        IntegerArgumentType.getInteger(ctx, "show"), false)))));

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("visited")
                .executes(ctx -> {
                    VisitedTracker.ensureLoaded(container());
                    msg(ctx.getSource(), "Visited " + VisitedTracker.visitedCount() + " of " + VisitedTracker.total()
                            + " " + VisitedTracker.label() + " spots (visited ones are removed from the map).");
                    return 1;
                }));

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("show")
                .then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument("count", IntegerArgumentType.integer(1, 2_000))
                        .executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            VisitedTracker.ensureLoaded(container());
                            VisitedTracker.setShow(container(), IntegerArgumentType.getInteger(ctx, "count"));
                            if (mc.player != null) {
                                String err = XaeroLive.add(VisitedTracker.nearestUnvisited(mc.player.getX(), mc.player.getZ()),
                                        WAYPOINT_Y, WAYPOINT_COLOR, VisitedTracker.label(), Set.of());
                                msg(ctx.getSource(), err == null ? "Map now shows the nearest " + VisitedTracker.show() + " not-yet-visited spots."
                                        : "Saved, but couldn't update Xaero live: " + err);
                            }
                            return 1;
                        })));

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("resetvisited")
                .executes(ctx -> {
                    VisitedTracker.reset(container());
                    msg(ctx.getSource(), "Visited list cleared. Run /endcities show <n> to bring them back on the map.");
                    return 1;
                }));

        root.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("clear")
                .executes(ctx -> {
                    try {
                        Path f = XaeroWaypointWriter.fileFor(FabricLoader.getInstance().getGameDir(), container());
                        int n = XaeroWaypointWriter.remove(f);
                        int live = XaeroLive.remove();
                        msg(ctx.getSource(), live >= 0 ? "Removed the EndCities waypoint set."
                                : "Removed " + n + " waypoints from the file. Rejoin the world to reload Xaero's waypoints.");
                    } catch (Exception e) {
                        msg(ctx.getSource(), "Failed: " + e);
                    }
                    return 1;
                }));

        d.register(root);
    }

    private int scan(FabricClientCommandSource src, int radius, int max, boolean shipOnly) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;

        Long seed = resolveSeed();
        if (seed == null) {
            msg(src, "No seed known. Run: /endcities seed <seed>");
            return 0;
        }
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        String container = container();
        Path file = XaeroWaypointWriter.fileFor(FabricLoader.getInstance().getGameDir(), container);

        msg(src, "Scanning " + radius + " blocks around you (seed " + seed + ")...");
        CompletableFuture.runAsync(() -> {
            try {
                List<EndCityFinder.City> all = new EndCityFinder(seed).find(px, pz, radius, shipOnly);
                List<EndCityFinder.City> keep = all.size() > KEEP_MAX ? all.subList(0, KEEP_MAX) : all;
                String label = shipOnly ? "Elytra Ship" : "End City";
                final List<EndCityFinder.City>[] shown = new List[1];
                final String[] liveResult = new String[1];
                // Xaero's data must be touched on the game thread; wait for it here
                CompletableFuture<Void> done = new CompletableFuture<>();
                mc.execute(() -> {
                    try {
                        VisitedTracker.setScan(container, label, keep, max);
                        shown[0] = VisitedTracker.nearestUnvisited(px, pz);
                        liveResult[0] = XaeroLive.add(shown[0], WAYPOINT_Y, WAYPOINT_COLOR, label, Set.of());
                    } finally {
                        done.complete(null);
                    }
                });
                done.join();
                boolean live = liveResult[0] == null;
                if (!live) {
                    XaeroWaypointWriter.write(file, shown[0], WAYPOINT_Y, WAYPOINT_COLOR, label, Set.of()); // fallback: file
                }

                StringBuilder sb = new StringBuilder();
                sb.append("Found ").append(all.size()).append(shipOnly ? " End Cities with an End Ship (elytra), showing the nearest " : " End Cities, showing the nearest ").append(shown[0].size())
                        .append(" waypoints (set \"").append(XaeroWaypointWriter.SET_NAME).append("\", End dimension).\n");
                for (int i = 0; i < Math.min(5, shown[0].size()); i++) {
                    EndCityFinder.City c = shown[0].get(i);
                    sb.append("  nearest #").append(i + 1).append(": ").append(c.x()).append(", ").append(c.z())
                            .append("  (").append((int) c.distance()).append(" blocks)\n");
                }
                if (live) {
                    sb.append("Added live to Xaero's Minimap/World Map. Open the waypoint menu, End dimension, set \"")
                            .append(XaeroWaypointWriter.SET_NAME).append("\".");
                } else {
                    sb.append("Couldn't add live (").append(liveResult[0]).append(").\nSaved to file instead: ")
                            .append(file).append("\nLeave and rejoin the world so Xaero loads them.");
                }
                mc.execute(() -> msg(src, sb.toString()));
            } catch (Throwable t) {
                mc.execute(() -> msg(src, "End City scan failed: " + t));
            }
        });
        return 1;
    }

    // ---- helpers ---------------------------------------------------------------------------

    private static void msg(FabricClientCommandSource src, String text) {
        src.sendFeedback(Component.literal(text));
    }

    private static long parseSeed(String s) {
        s = s.trim();
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return s.hashCode(); // vanilla treats non-numeric seeds as String.hashCode()
        }
    }

    /** Singleplayer: ask the integrated server. Multiplayer: seed saved earlier via /endcities seed. */
    private static Long resolveSeed() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server != null) {
            return server.overworld().getSeed();
        }
        return loadSeed(container());
    }

    /** Folder name Xaero uses for this world / server under XaeroWaypoints/. */
    private static String container() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server != null) {
            Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            return root.getFileName().toString();
        }
        ServerData sd = mc.getCurrentServer();
        String ip = sd != null ? sd.ip : "unknown";
        return "Multiplayer_" + ip.replace(":", "§");
    }

    private static Path seedFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("endcitywp-seeds.properties");
    }

    private static void saveSeed(String container, long seed) {
        try {
            Properties p = new Properties();
            Path f = seedFile();
            if (Files.exists(f)) try (InputStream in = Files.newInputStream(f)) { p.load(in); }
            p.setProperty(container, Long.toString(seed));
            try (OutputStream out = Files.newOutputStream(f)) { p.store(out, "End City Waypoints: seeds per world/server"); }
        } catch (Exception ignored) {
        }
    }

    private static Long loadSeed(String container) {
        try {
            Path f = seedFile();
            if (!Files.exists(f)) return null;
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(f)) { p.load(in); }
            String v = p.getProperty(container);
            return v == null ? null : Long.parseLong(v);
        } catch (Exception e) {
            return null;
        }
    }
}
