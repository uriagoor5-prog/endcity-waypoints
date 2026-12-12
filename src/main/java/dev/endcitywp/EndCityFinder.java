package dev.endcitywp;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.IntStream;

/**
 * Seed-only End City locator. Re-implements vanilla's:
 *  - RandomSpreadStructurePlacement for end_city (spacing 20, separation 11, salt 10387313, triangular)
 *  - TheEndBiomeSource / EndIslandDensityFunction (to know if a chunk is End Highlands / Midlands)
 *
 * The final "terrain height >= 60" check vanilla does needs the full 3D End noise and is not
 * reproduced, so a small number of results may be cities that vanilla skipped.
 */
public final class EndCityFinder {
    public record City(int x, int z, double distance) {}

    private static final int SPACING = 20;
    private static final int SEPARATION = 11;
    private static final long SALT = 10387313L;

    private final long seed;
    private final SimplexNoise islandNoise;

    public EndCityFinder(long seed) {
        this.seed = seed;
        RandomSource random = new LegacyRandomSource(seed);
        for (int i = 0; i < 17292; i++) {
            random.nextInt(); // consumeCount(17292)
        }
        this.islandNoise = new SimplexNoise(random);
    }

    // ---- End island height / biome ---------------------------------------------------------

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private float islandHeight(int x, int z) {
        int i = x / 2;
        int j = z / 2;
        int k = x % 2;
        int l = z % 2;
        float f = clamp(100.0F - (float) Math.sqrt((long) x * x + (long) z * z) * 8.0F, -100.0F, 80.0F);

        for (int m = -12; m <= 12; m++) {
            for (int n = -12; n <= 12; n++) {
                long o = i + m;
                long p = j + n;
                if (o * o + p * p > 4096L && islandNoise.getValue((double) o, (double) p) < -0.9F) {
                    float g = (float) ((Math.abs(o) * 3439L + Math.abs(p) * 147L) % 13L) + 9.0F;
                    float h = (float) (k + m * 2);
                    float q = (float) (l + n * 2);
                    float r = clamp(100.0F - (float) Math.sqrt(h * h + q * q) * g, -100.0F, 80.0F);
                    f = Math.max(f, r);
                }
            }
        }
        return f;
    }

    /** True if the chunk's End biome is end_highlands or end_midlands (the only biomes cities spawn in). */
    private boolean isCityBiome(int chunkX, int chunkZ) {
        if ((long) chunkX * chunkX + (long) chunkZ * chunkZ <= 4096L) {
            return false; // central island
        }
        double erosion = (islandHeight(chunkX * 2 + 1, chunkZ * 2 + 1) - 8.0F) / 128.0;
        return erosion >= -0.0625; // midlands (>= -0.0625) and highlands (> 0.25)
    }

    // ---- Structure placement ---------------------------------------------------------------

    private int[] potentialChunk(int regionX, int regionZ) {
        long s = (long) regionX * 341873128712L + (long) regionZ * 132897987541L + seed + SALT;
        Random r = new Random(s); // same LCG as LegacyRandomSource
        int bound = SPACING - SEPARATION;
        int a = (r.nextInt(bound) + r.nextInt(bound)) / 2;
        int b = (r.nextInt(bound) + r.nextInt(bound)) / 2;
        return new int[]{regionX * SPACING + a, regionZ * SPACING + b};
    }

    /** All likely End Cities within {@code radius} blocks of (centerX, centerZ), nearest first. */
    public List<City> find(double centerX, double centerZ, int radius, boolean shipOnly) {
        int minChunkX = (int) Math.floor((centerX - radius) / 16.0);
        int maxChunkX = (int) Math.floor((centerX + radius) / 16.0);
        int minChunkZ = (int) Math.floor((centerZ - radius) / 16.0);
        int maxChunkZ = (int) Math.floor((centerZ + radius) / 16.0);
        int minRx = Math.floorDiv(minChunkX, SPACING) - 1;
        int maxRx = Math.floorDiv(maxChunkX, SPACING) + 1;
        int minRz = Math.floorDiv(minChunkZ, SPACING) - 1;
        int maxRz = Math.floorDiv(maxChunkZ, SPACING) + 1;

        ConcurrentLinkedQueue<City> out = new ConcurrentLinkedQueue<>();
        double r2 = (double) radius * radius;

        IntStream.rangeClosed(minRx, maxRx).parallel().forEach(rx -> {
            for (int rz = minRz; rz <= maxRz; rz++) {
                int[] c = potentialChunk(rx, rz);
                int bx = c[0] * 16 + 7;
                int bz = c[1] * 16 + 7;
                double dx = bx - centerX;
                double dz = bz - centerZ;
                double d2 = dx * dx + dz * dz;
                if (d2 > r2) continue;
                if (!isCityBiome(c[0], c[1])) continue;
                if (shipOnly) {
                    int[] ship = ShipFinder.shipPosition(seed, c[0], c[1]);
                    if (ship == null) continue; // this city has no End Ship (no elytra)
                    double sx = ship[0] - centerX;
                    double sz = ship[1] - centerZ;
                    out.add(new City(ship[0], ship[1], Math.sqrt(sx * sx + sz * sz)));
                } else {
                    out.add(new City(bx, bz, Math.sqrt(d2)));
                }
            }
        });

        List<City> list = new ArrayList<>(out);
        list.sort((a, b) -> Double.compare(a.distance(), b.distance()));
        return list;
    }
}
