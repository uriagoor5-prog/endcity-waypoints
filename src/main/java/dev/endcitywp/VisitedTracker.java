package dev.endcitywp;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Remembers which scanned spots you have visited (saved per world/server in the config folder). */
public final class VisitedTracker {
    private static List<EndCityFinder.City> cities = new ArrayList<>();
    private static Set<Long> visited = new HashSet<>();
    private static String label = "Elytra Ship";
    private static int show = 50;
    private static String loadedFor = null;

    private VisitedTracker() {}

    private static Path file(String container) {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("endcitywp-visited-" + container.replaceAll("[^A-Za-z0-9._-]", "_") + ".txt");
    }

    public static synchronized void ensureLoaded(String container) {
        if (container.equals(loadedFor)) return;
        loadedFor = container;
        cities = new ArrayList<>();
        visited = new HashSet<>();
        label = "Elytra Ship";
        show = 50;
        try {
            Path f = file(container);
            if (!Files.exists(f)) return;
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            if (!lines.isEmpty()) {
                String[] h = lines.get(0).split("\t");
                label = h[0];
                if (h.length > 1) show = Integer.parseInt(h[1]);
            }
            for (int i = 1; i < lines.size(); i++) {
                String[] p = lines.get(i).trim().split(" ");
                if (p.length < 3) continue;
                int x = Integer.parseInt(p[0]);
                int z = Integer.parseInt(p[1]);
                cities.add(new EndCityFinder.City(x, z, 0));
                if (p[2].equals("1")) visited.add(XaeroLive.key(x, z));
            }
        } catch (Exception ignored) {
        }
    }

    /** Called after a scan: replaces the list but keeps "visited" for spots that are still in it. */
    public static synchronized void setScan(String container, String newLabel, List<EndCityFinder.City> found, int newShow) {
        ensureLoaded(container);
        Set<Long> keep = new HashSet<>();
        for (EndCityFinder.City c : found) {
            long k = XaeroLive.key(c.x(), c.z());
            if (visited.contains(k)) keep.add(k);
        }
        cities = new ArrayList<>(found);
        visited = keep;
        label = newLabel;
        show = newShow;
        save(container);
    }

    /** @return spots newly marked visited because the player (px, pz) is within 60 blocks. */
    public static synchronized List<EndCityFinder.City> check(String container, double px, double pz) {
        ensureLoaded(container);
        List<EndCityFinder.City> fresh = new ArrayList<>();
        for (EndCityFinder.City c : cities) {
            long k = XaeroLive.key(c.x(), c.z());
            if (visited.contains(k)) continue;
            double dx = c.x() - px;
            double dz = c.z() - pz;
            if (dx * dx + dz * dz <= 60.0 * 60.0) {
                visited.add(k);
                fresh.add(c);
            }
        }
        if (!fresh.isEmpty()) save(container);
        return fresh;
    }

    public static synchronized void reset(String container) {
        ensureLoaded(container);
        visited = new HashSet<>();
        save(container);
    }

    public static synchronized void setShow(String container, int n) {
        ensureLoaded(container);
        show = n;
        save(container);
    }

    public static synchronized int show() { return show; }

    /** The spots to put on the map: the nearest not-yet-visited ones to (px, pz). */
    public static synchronized List<EndCityFinder.City> nearestUnvisited(double px, double pz) {
        List<EndCityFinder.City> out = new ArrayList<>();
        for (EndCityFinder.City c : cities) {
            if (!visited.contains(XaeroLive.key(c.x(), c.z()))) {
                double dx = c.x() - px, dz = c.z() - pz;
                out.add(new EndCityFinder.City(c.x(), c.z(), Math.sqrt(dx * dx + dz * dz)));
            }
        }
        out.sort((a, b) -> Double.compare(a.distance(), b.distance()));
        return out.size() > show ? new ArrayList<>(out.subList(0, show)) : out;
    }

    public static synchronized List<EndCityFinder.City> cities() { return new ArrayList<>(cities); }
    public static synchronized Set<Long> visitedCopy() { return new HashSet<>(visited); }
    public static synchronized String label() { return label; }
    public static synchronized int visitedCount() { return visited.size(); }
    public static synchronized int total() { return cities.size(); }

    private static void save(String container) {
        try {
            List<String> out = new ArrayList<>();
            out.add(label + "\t" + show);
            for (EndCityFinder.City c : cities) {
                out.add(c.x() + " " + c.z() + " " + (visited.contains(XaeroLive.key(c.x(), c.z())) ? "1" : "0"));
            }
            Files.write(file(container), out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }
}
