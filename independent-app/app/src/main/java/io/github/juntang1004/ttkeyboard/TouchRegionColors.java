package io.github.juntang1004.ttkeyboard;

import java.util.Arrays;

/** Colors the ownership map using the boundaries that are actually visible. */
final class TouchRegionColors {
    private static final long FOUR_COLORS = 0b1111;
    private static final int SEARCH_LIMIT = 12_000;

    private final long[] neighbors;
    private final int[] colors;
    private int searchBudget = SEARCH_LIMIT;

    private TouchRegionColors(int keys) {
        neighbors = new long[keys];
        colors = new int[keys];
        Arrays.fill(colors, -1);
    }

    static int[] assign(int[] owners, int width, int keys) {
        TouchRegionColors graph = new TouchRegionColors(keys);
        for (int cell = 0; cell < owners.length; cell++) {
            if ((cell + 1) % width != 0) graph.connect(owners[cell], owners[cell + 1]);
            if (cell + width < owners.length) graph.connect(owners[cell], owners[cell + width]);
        }
        if (!graph.colorWithFour(keys, 0)) {
            // Disconnected areas painted for one key can make the graph require more colors.
            for (int i = 0; i < keys; i++) {
                int key = graph.nextKey();
                graph.colors[key] = Long.numberOfTrailingZeros(~graph.usedByNeighbors(key));
            }
        }
        return graph.colors;
    }

    private void connect(int a, int b) {
        if (a == b || a < 0 || b < 0 || a >= neighbors.length || b >= neighbors.length) return;
        neighbors[a] |= 1L << b;
        neighbors[b] |= 1L << a;
    }

    private boolean colorWithFour(int uncolored, int usedColors) {
        if (uncolored == 0) return true;
        if (searchBudget-- <= 0) return false;
        int key = nextKey();
        long allowed = FOUR_COLORS & ~usedByNeighbors(key);
        // Try each used color and at most one new color. The unused colors are interchangeable.
        for (int color = 0; color <= usedColors && color < 4; color++) {
            if ((allowed & (1L << color)) == 0) continue;
            colors[key] = color;
            if (colorWithFour(uncolored - 1, Math.max(usedColors, color + 1))) return true;
            colors[key] = -1;
        }
        return false;
    }

    private int nextKey() {
        int best = -1, bestSaturation = -1, bestDegree = -1;
        for (int key = 0; key < colors.length; key++) {
            if (colors[key] >= 0) continue;
            int saturation = Long.bitCount(usedByNeighbors(key));
            int degree = Long.bitCount(neighbors[key]);
            if (saturation > bestSaturation || (saturation == bestSaturation && degree > bestDegree)) {
                best = key;
                bestSaturation = saturation;
                bestDegree = degree;
            }
        }
        return best;
    }

    private long usedByNeighbors(int key) {
        long used = 0;
        for (long remaining = neighbors[key]; remaining != 0; remaining &= remaining - 1) {
            int color = colors[Long.numberOfTrailingZeros(remaining)];
            if (color >= 0) used |= 1L << color;
        }
        return used;
    }
}
