package dev.endcitywp;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Replays vanilla's End City piece generation for one city to find out whether it
 * spawns an End Ship (the ship holds the elytra). Port of the logic verified in
 * Cubitect/cubiomes (MIT), which mirrors EndCityPieces in the game.
 */
public final class ShipFinder {
    private ShipFinder() {}

    // piece types, same order as the size table below
    private static final int BASE_FLOOR = 0, BASE_ROOF = 1, BRIDGE_END = 2, BRIDGE_GENTLE_STAIRS = 3,
            BRIDGE_PIECE = 4, BRIDGE_STEEP_STAIRS = 5, FAT_TOWER_BASE = 6, FAT_TOWER_MIDDLE = 7,
            FAT_TOWER_TOP = 8, SECOND_FLOOR_1 = 9, SECOND_FLOOR_2 = 10, SECOND_ROOF = 11, END_SHIP = 12,
            THIRD_FLOOR_1 = 13, THIRD_FLOOR_2 = 14, THIRD_ROOF = 15, TOWER_BASE = 16, TOWER_FLOOR = 17,
            TOWER_PIECE = 18, TOWER_TOP = 19;

    private static final int[][] SIZE = {
            {9, 3, 9}, {11, 1, 11}, {4, 5, 1}, {4, 6, 7}, {4, 5, 3}, {4, 6, 3}, {12, 3, 12}, {12, 7, 12},
            {16, 5, 16}, {11, 7, 11}, {11, 7, 11}, {13, 1, 13}, {12, 23, 28}, {13, 7, 13}, {13, 7, 13},
            {15, 1, 15}, {6, 6, 6}, {6, 3, 6}, {6, 3, 6}, {8, 4, 8}};

    private static final class Piece {
        int type, rot, depth;
        int px, py, pz;
        int x0, y0, z0, x1, y1, z1;
    }

    private static final class Env {
        final List<Piece> list;
        final Random rng;
        final boolean[] ship;
        int y;

        Env(List<Piece> list, Random rng, boolean[] ship, int y) {
            this.list = list;
            this.rng = rng;
            this.ship = ship;
            this.y = y;
        }
    }

    private interface Gen {
        boolean run(Env env, Piece current, int depth);
    }

    /** @return {x, z} of the End Ship for the city starting in this chunk, or null if it has none. */
    public static int[] shipPosition(long worldSeed, int chunkX, int chunkZ) {
        // WorldgenRandom.setLargeFeatureSeed
        Random rng = new Random(worldSeed);
        long a = rng.nextLong();
        long b = rng.nextLong();
        rng.setSeed((long) chunkX * a ^ (long) chunkZ * b ^ worldSeed);

        int rot = rng.nextInt(4);
        Env env = new Env(new ArrayList<>(), rng, new boolean[1], 0);
        int x = chunkX * 16 + 8;
        int z = chunkZ * 16 + 8;
        Piece base = add(env, null, rot, x, 0, z, BASE_FLOOR);
        base = add(env, base, rot, -1, 0, -1, SECOND_FLOOR_1);
        base = add(env, base, rot, -1, 4, -1, THIRD_FLOOR_1);
        base = add(env, base, rot, -1, 8, -1, THIRD_ROOF);
        recurse(ShipFinder::genTower, env, base, 1);

        for (Piece p : env.list) {
            if (p.type == END_SHIP) {
                return new int[]{(p.x0 + p.x1) / 2, (p.z0 + p.z1) / 2};
            }
        }
        return null;
    }

    private static Piece add(Env env, Piece prev, int rot, int px, int py, int pz, int typ) {
        Piece p = new Piece();
        p.rot = rot;
        p.type = typ;
        p.depth = 0;
        int sx = SIZE[typ][0], sy = SIZE[typ][1], sz = SIZE[typ][2];
        int ox = px, oy = py, oz = pz;
        if (prev != null) {
            ox = prev.px;
            oy = prev.py;
            oz = prev.pz;
        }
        p.px = ox; p.py = oy; p.pz = oz;
        p.x0 = p.x1 = ox;
        p.y0 = p.y1 = oy;
        p.z0 = p.z1 = oz;
        p.y1 += sy;
        switch (rot) {
            case 0 -> { p.x1 += sx; p.z1 += sz; }
            case 1 -> { p.x0 -= sz; p.z1 += sx; }
            case 2 -> { p.x0 -= sx; p.z0 -= sz; }
            default -> { p.x1 += sz; p.z0 -= sx; }
        }
        if (prev != null) {
            int dx = 0, dy = py, dz = 0;
            switch (prev.rot) {
                case 0 -> { dx += px; dz += pz; }
                case 1 -> { dx -= pz; dz += px; }
                case 2 -> { dx -= px; dz -= pz; }
                default -> { dx += pz; dz -= px; }
            }
            p.px += dx; p.py += dy; p.pz += dz;
            p.x0 += dx; p.y0 += dy; p.z0 += dz;
            p.x1 += dx; p.y1 += dy; p.z1 += dz;
        }
        env.list.add(p);
        return p;
    }

    private static boolean recurse(Gen gen, Env env, Piece current, int depth) {
        if (depth > 8) return false;
        Env local = new Env(new ArrayList<>(), env.rng, env.ship, env.y);
        if (!gen.run(local, current, depth)) return false;
        int genDepth = env.rng.nextInt();
        for (Piece p : local.list) {
            p.depth = genDepth;
            for (Piece q : env.list) {
                if (q.x1 >= p.x0 && q.x0 <= p.x1 && q.z1 >= p.z0 && q.z0 <= p.z1
                        && q.y1 >= p.y0 && q.y0 <= p.y1) {
                    if (current.depth != q.depth) return false;
                    break;
                }
            }
        }
        env.list.addAll(local.list);
        return true;
    }

    private static boolean genTower(Env env, Piece current, int depth) {
        int rot = current.rot;
        int x = 3 + env.rng.nextInt(2);
        int z = 3 + env.rng.nextInt(2);
        Piece base = current;
        base = add(env, base, rot, x, -3, z, TOWER_BASE);
        base = add(env, base, rot, 0, 7, 0, TOWER_PIECE);
        boolean hasFloor = env.rng.nextInt(3) == 0;
        int floorCnt = 1 + env.rng.nextInt(3);
        for (int i = 0; i < floorCnt; i++) {
            base = add(env, base, rot, 0, 4, 0, TOWER_PIECE);
            if (i < floorCnt - 1 && env.rng.nextBoolean()) hasFloor = true;
        }
        if (hasFloor) {
            int[][] binfo = {{0, 1, -1, 0}, {1, 6, -1, 1}, {3, 0, -1, 5}, {2, 5, -1, 6}};
            for (int i = 0; i < 4; i++) {
                if (!env.rng.nextBoolean()) continue;
                int brot = (rot + binfo[i][0]) & 3;
                Piece bridge = add(env, base, brot, binfo[i][1], binfo[i][2], binfo[i][3], BRIDGE_END);
                recurse(ShipFinder::genBridge, env, bridge, depth + 1);
            }
        } else if (depth != 7) {
            return recurse(ShipFinder::genFatTower, env, base, depth + 1);
        }
        add(env, base, rot, -1, 4, -1, TOWER_TOP);
        return true;
    }

    private static boolean genBridge(Env env, Piece current, int depth) {
        int rot = current.rot;
        int floorCnt = 1 + env.rng.nextInt(4);
        Piece base = current;
        base = add(env, base, rot, 0, 0, -4, BRIDGE_PIECE);
        base.depth = -1;
        int y = 0;
        for (int i = 0; i < floorCnt; i++) {
            if (env.rng.nextBoolean()) {
                base = add(env, base, rot, 0, y, -4, BRIDGE_PIECE);
                y = 0;
                continue;
            }
            if (env.rng.nextBoolean()) {
                base = add(env, base, rot, 0, y, -4, BRIDGE_STEEP_STAIRS);
            } else {
                base = add(env, base, rot, 0, y, -8, BRIDGE_GENTLE_STAIRS);
            }
            y = 4;
        }
        if (!env.ship[0] && env.rng.nextInt(10 - depth) == 0) {
            int x = -8 + env.rng.nextInt(8);
            int z = -70 + env.rng.nextInt(10);
            base = add(env, base, rot, x, y, z, END_SHIP);
            env.ship[0] = true;
        } else {
            env.y = y + 1;
            if (!recurse(ShipFinder::genHouseTower, env, base, depth + 1)) return false;
        }
        base = add(env, base, (rot + 2) & 3, 4, y, 0, BRIDGE_END);
        base.depth = -1;
        return true;
    }

    private static boolean genHouseTower(Env env, Piece current, int depth) {
        if (depth > 8) return false;
        int rot = current.rot;
        Piece base = current;
        base = add(env, base, rot, -3, env.y, -11, BASE_FLOOR);
        int size = env.rng.nextInt(3);
        if (size == 0) {
            add(env, base, rot, -1, 4, -1, BASE_ROOF);
            return true;
        }
        base = add(env, base, rot, -1, 0, -1, SECOND_FLOOR_2);
        if (size == 1) {
            base = add(env, base, rot, -1, 8, -1, SECOND_ROOF);
        } else {
            base = add(env, base, rot, -1, 4, -1, THIRD_FLOOR_2);
            base = add(env, base, rot, -1, 8, -1, THIRD_ROOF);
        }
        recurse(ShipFinder::genTower, env, base, depth + 1);
        return true;
    }

    private static boolean genFatTower(Env env, Piece current, int depth) {
        int rot = current.rot;
        Piece base = current;
        base = add(env, base, rot, -3, 4, -3, FAT_TOWER_BASE);
        base = add(env, base, rot, 0, 4, 0, FAT_TOWER_MIDDLE);
        int[][] binfo = {{0, 4, -1, 0}, {1, 12, -1, 4}, {3, 0, -1, 8}, {2, 8, -1, 12}};
        for (int j = 0; j < 2 && env.rng.nextInt(3) != 0; j++) {
            base = add(env, base, rot, 0, 8, 0, FAT_TOWER_MIDDLE);
            for (int i = 0; i < 4; i++) {
                if (!env.rng.nextBoolean()) continue;
                int brot = (rot + binfo[i][0]) & 3;
                Piece bridge = add(env, base, brot, binfo[i][1], binfo[i][2], binfo[i][3], BRIDGE_END);
                recurse(ShipFinder::genBridge, env, bridge, depth + 1);
            }
        }
        add(env, base, rot, -2, 8, -2, FAT_TOWER_TOP);
        return true;
    }
}
