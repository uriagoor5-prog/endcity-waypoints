package dev.endcitywp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Writes End City waypoints straight into Xaero's Minimap waypoint file for the End
 * (XaeroWaypoints/&lt;container&gt;/dim%1/mw$default_1.txt). Xaero's World Map shows the same waypoints.
 * They go in their own waypoint set ("EndCities") so they can be hidden/removed as a group.
 */
public final class XaeroWaypointWriter {
    public static final String SET_NAME = "EndCities";
    private static final String DEFAULT_SET = "gui.xaero_default";
    private static final String HEADER =
            "#\n#waypoint:name:initials:x:y:z:color:disabled:type:set:rotate_on_tp:tp_yaw:visibility_type:destination\n#\n";

    private XaeroWaypointWriter() {}

    public static Path fileFor(Path gameDir, String container) {
        return gameDir.resolve("XaeroWaypoints").resolve(container).resolve("dim%1").resolve("mw$default_1.txt");
    }

    public static void write(Path file, List<EndCityFinder.City> cities, int y, int color, String label, Set<Long> visited) throws IOException {
        Files.createDirectories(file.getParent());
        List<String> existing = Files.exists(file) ? Files.readAllLines(file, StandardCharsets.UTF_8) : new ArrayList<>();

        List<String> out = new ArrayList<>();
        boolean sawSets = false;
        for (String line : existing) {
            if (line.startsWith("sets:")) {
                sawSets = true;
                List<String> sets = new ArrayList<>(List.of(line.substring(5).split(":")));
                if (!sets.contains(SET_NAME)) sets.add(SET_NAME);
                out.add("sets:" + String.join(":", sets));
            } else if (isOurWaypoint(line)) {
                // dropped, re-added below
            } else {
                out.add(line);
            }
        }
        if (!sawSets) {
            // header + sets line at the top for a fresh file
            List<String> fresh = new ArrayList<>(List.of(HEADER.split("\n")));
            fresh.add("sets:" + DEFAULT_SET + ":" + SET_NAME);
            fresh.add("#");
            fresh.addAll(out);
            out = fresh;
        }

        int n = 1;
        for (EndCityFinder.City c : cities) {
            boolean v = visited.contains(XaeroLive.key(c.x(), c.z()));
            out.add("waypoint:" + (v ? "Visited " : "") + label + " " + n++ + ":" + (v ? 'V' : label.charAt(0)) + ":"
                    + c.x() + ":" + y + ":" + c.z() + ":" + (v ? XaeroLive.VISITED_COLOR : color)
                    + ":false:0:" + SET_NAME + ":false:0:0:false");
        }
        Files.write(file, out, StandardCharsets.UTF_8);
    }

    public static int remove(Path file) throws IOException {
        if (!Files.exists(file)) return 0;
        List<String> out = new ArrayList<>();
        int removed = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (isOurWaypoint(line)) { removed++; continue; }
            if (line.startsWith("sets:")) {
                List<String> sets = new ArrayList<>(List.of(line.substring(5).split(":")));
                sets.remove(SET_NAME);
                out.add("sets:" + String.join(":", sets));
            } else {
                out.add(line);
            }
        }
        Files.write(file, out, StandardCharsets.UTF_8);
        return removed;
    }

    private static boolean isOurWaypoint(String line) {
        if (!line.startsWith("waypoint:")) return false;
        String[] p = line.split(":", -1);
        return p.length > 9 && SET_NAME.equals(p[9]);
    }
}
