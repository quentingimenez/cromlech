/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class GridTest {
    private static final Column HERE = new Column(5, 5);
    private static final Column NEXT = new Column(6, 5);

    @Test
    void itGoesAroundTheChosenOnes() {
        Grid grid = new Grid(List.of(HERE, NEXT), 3);
        assertEquals(2, grid.inside());
        assertEquals(8 * 7, grid.size());
        Set<Column> all = new HashSet<>();
        for (int number = 0; number < grid.size(); number++)
            all.add(grid.column(number));
        assertEquals(grid.size(), all.size());
        assertTrue(all.contains(new Column(2, 2)) && all.contains(new Column(9, 8)));
        assertEquals(1, new Grid(List.of(HERE), 0).size());
    }

    @Test
    void eachOneKnowsThoseNextToIt() {
        Grid grid = new Grid(List.of(HERE, NEXT, new Column(4, 6)), 0);
        int none = Grid.NOTHING;
        assertArrayEquals(new int[]{1, none, none, none, none, none, 2, none}, grid.near(0));
        assertArrayEquals(new int[]{none, 0, none, none, none, none, none, none}, grid.near(1));
        assertArrayEquals(new int[]{none, none, none, none, none, 0, none, none}, grid.near(2));
    }

    @Test
    void whatTouchesIsOnePiece() {
        Column corner = new Column(7, 6);
        Column far = new Column(9, 6);
        List<List<Column>> pieces = new Grid(List.of(HERE, far, NEXT, corner), 0).pieces();
        assertEquals(2, pieces.size());
        assertEquals(Set.of(HERE, NEXT, corner), Set.copyOf(pieces.getFirst()));
        assertEquals(List.of(far), pieces.getLast());
    }

    private static Grid line(int length) {
        return new Grid(IntStream.range(0, length).mapToObj(x -> new Column(x, 0)).toList(), 0);
    }

    @Test
    void theNearestKnownOneIsFound() {
        assertArrayEquals(new int[]{0, 0, 0, 5, 5, 5}, line(6).nearest(number -> number % 5 == 0));
        assertArrayEquals(new int[]{Grid.NOTHING, Grid.NOTHING}, line(2).nearest(number -> false));
    }

    @Test
    void heightsBecomeASlope() {
        double[] heights = {0, 0, 0, 8, 8};
        line(5).smooth(heights, number -> number == 0 || number == 4, 1);
        assertArrayEquals(new double[]{0, 0, 4, 4, 8}, heights);
        line(5).smooth(heights, number -> number == 0 || number == 4, 200);
        assertArrayEquals(new double[]{0, 2, 4, 6, 8}, heights, 1e-6);
        double[] alone = {3};
        line(1).smooth(alone, number -> false, 2);
        assertArrayEquals(new double[]{3}, alone);
    }
}
