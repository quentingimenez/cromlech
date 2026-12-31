/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/**
 * Where a block is for what keeps many of them: in a box of eight blocks, and its number in there. A flat building has
 * few blocks in each: a larger box would be mostly empty.
 */
final class Boxes {
    /** How many blocks there are in one. */
    static final int SIZE = 512;
    /** Further than the world goes. */
    private static final int FARTHEST = 1 << 25;
    private static final int HIGHEST = 1 << 11;
    private static final int SIDE = 3;
    private static final int INSIDE = (1 << SIDE) - 1;
    private static final int BITS = 23;
    private static final int BITS_UP = 18;
    private static final int PACKED = 26;
    private static final int PACKED_UP = 12;
    /** Not a place: the west end is beyond the world. */
    static final long NOWHERE = Long.MIN_VALUE;

    private Boxes() {
    }

    static boolean isInWorld(int x, int y, int z) {
        return x > -FARTHEST && x < FARTHEST && y >= -HIGHEST && y < HIGHEST && z > -FARTHEST && z < FARTHEST;
    }

    static void check(int x, int y, int z) {
        if (!isInWorld(x, y, z))
            throw new IllegalArgumentException("Beyond the world: " + x + " " + y + " " + z);
    }

    static long key(int x, int y, int z) {
        return (long) (x >> SIDE) << BITS + BITS_UP | (z >> SIDE & (1L << BITS) - 1) << BITS_UP
                | y >> SIDE & (1L << BITS_UP) - 1;
    }

    static int number(int x, int y, int z) {
        return (y & INSIDE) << 2 * SIDE | (z & INSIDE) << SIDE | x & INSIDE;
    }

    static int x(long key, int number) {
        return (int) (key >> BITS + BITS_UP) << SIDE | number & INSIDE;
    }

    static int y(long key, int number) {
        return (int) (key << Long.SIZE - BITS_UP >> Long.SIZE - BITS_UP) << SIDE | number >> 2 * SIDE;
    }

    static int z(long key, int number) {
        return (int) (key << Long.SIZE - BITS_UP - BITS >> Long.SIZE - BITS) << SIDE | number >> SIDE & INSIDE;
    }

    static Cell cell(long key, int number) {
        return new Cell(x(key, number), y(key, number), z(key, number));
    }

    // --- A place in one number

    static long pack(int x, int y, int z) {
        check(x, y, z);
        return (long) x << PACKED + PACKED_UP | (z & (1L << PACKED) - 1) << PACKED_UP | y & (1L << PACKED_UP) - 1;
    }

    static Cell unpack(long place) {
        return new Cell((int) (place >> PACKED + PACKED_UP),
                (int) (place << Long.SIZE - PACKED_UP >> Long.SIZE - PACKED_UP),
                (int) (place << Long.SIZE - PACKED_UP - PACKED >> Long.SIZE - PACKED));
    }
}
