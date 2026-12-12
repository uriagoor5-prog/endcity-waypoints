package dev.endcitywp;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

/**
 * Adds waypoints to Xaero's Minimap while the game is running (no rejoin needed).
 * Uses reflection against Xaero's classes so there is no compile-time dependency; calls
 * mirror the ones used by the open-source Server Waypoint mod. Must run on the client thread.
 */
public final class XaeroLive {
    private XaeroLive() {}

    private static Object call(Object target, String name, Object... args) throws Exception {
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            Class<?>[] pt = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < pt.length; i++) {
                if (args[i] != null && !wrap(pt[i]).isInstance(args[i])) { ok = false; break; }
            }
            if (!ok) continue;
            m.setAccessible(true);
            return m.invoke(target, args);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == int.class) return Integer.class;
        if (c == boolean.class) return Boolean.class;
        if (c == long.class) return Long.class;
        if (c == float.class) return Float.class;
        if (c == double.class) return Double.class;
        return c;
    }

    /** Xaero's world for the End dimension, or null if Xaero isn't ready. */
    private static Object endWorld(Object session) throws Exception {
        ResourceKey<Level> end = Level.END;
        Object manager = call(session, "getWorldManager");
        Level cur = Minecraft.getInstance().level;
        if (cur != null && cur.dimension().equals(end)) {
            Object auto = call(manager, "getAutoWorld");
            if (auto != null && end.equals(call(auto, "getDimId"))) return auto;
        }
        String dimId = (String) call(call(session, "getDimensionHelper"), "getDimensionDirectoryName", end);
        Object root = call(call(manager, "getAutoRootContainer"), "getPath");
        String node = (String) call(call(session, "getWorldStateUpdater"), "getPotentialWorldNode", end, false);
        Object fullPath = call(call(root, "resolve", dimId), "resolve", node);
        return call(manager, "getWorld", fullPath);
    }

    private static Object session() throws Exception {
        Class<?> hud = Class.forName("xaero.hud.minimap.BuiltInHudModules");
        Field f = hud.getField("MINIMAP");
        return call(f.get(null), "getCurrentSession");
    }

    /** @return null on success, otherwise a reason why live add isn't possible. */
    public static final int VISITED_COLOR = 10; // Xaero colour index: green

    public static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    public static String add(List<EndCityFinder.City> cities, int y, int colorIndex, String label, Set<Long> visited) {
        try {
            Object session = session();
            if (session == null) return "Xaero's Minimap session not active";
            Object world = endWorld(session);
            if (world == null) return "Xaero has no End waypoint world yet";

            String set = XaeroWaypointWriter.SET_NAME;
            call(world, "removeWaypointSet", set);
            Class<?> builderCls = Class.forName("xaero.hud.minimap.waypoint.set.WaypointSet$Builder");
            Object b = call(builderCls.getMethod("begin").invoke(null), "setName", set);
            Object waypointSet = call(b, "build");
            call(world, "addWaypointSet", waypointSet);

            Class<?> wpCls = Class.forName("xaero.common.minimap.waypoints.Waypoint");
            Class<?> colorCls = Class.forName("xaero.hud.minimap.waypoint.WaypointColor");
            Class<?> purposeCls = Class.forName("xaero.hud.minimap.waypoint.WaypointPurpose");
            Object color = colorCls.getMethod("fromIndex", int.class).invoke(null, colorIndex);
            Object visitedColor = colorCls.getMethod("fromIndex", int.class).invoke(null, VISITED_COLOR);
            Object purpose = purposeCls.getField("NORMAL").get(null);
            Constructor<?> ctor = wpCls.getConstructor(int.class, int.class, int.class, String.class, String.class,
                    colorCls, purposeCls, boolean.class, boolean.class);

            String initials = String.valueOf(label.charAt(0));
            int n = 1;
            for (EndCityFinder.City c : cities) {
                boolean v = visited.contains(key(c.x(), c.z()));
                Object wp = ctor.newInstance(c.x(), y, c.z(), (v ? "Visited " : "") + label + " " + n++,
                        v ? "V" : initials, v ? visitedColor : color, purpose, false, true);
                call(waypointSet, "add", wp);
            }
            try {
                call(call(session, "getWorldManagerIO"), "saveWorld", world);
            } catch (Throwable ignored) {
                // in-memory waypoints are already visible; Xaero saves them itself later
            }
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    /** @return number removed live, or -1 if Xaero isn't available. */
    public static int remove() {
        try {
            Object session = session();
            if (session == null) return -1;
            Object world = endWorld(session);
            if (world == null) return -1;
            call(world, "removeWaypointSet", XaeroWaypointWriter.SET_NAME);
            try {
                call(call(session, "getWorldManagerIO"), "saveWorld", world);
            } catch (Throwable ignored) {
            }
            return 0;
        } catch (Throwable t) {
            return -1;
        }
    }
}
