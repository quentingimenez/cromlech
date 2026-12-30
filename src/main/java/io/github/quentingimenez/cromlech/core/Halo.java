/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A light around some blocks, on the faces which can be seen: it starts from their sides and fades away from them.
 * Nothing is on the blocks themselves, and blocks side by side have one light around them all.
 */
public final class Halo {
    /** In a block. */
    public static final int PARTS = 16;
    /** Half a block: two lights never meet. */
    public static final int REACH = PARTS / 2;
    // A fin goes two blocks along the side it starts from for each block away from it
    private static final double FIN = Math.sqrt(5);

    private Halo() {
    }

    /** What is around the blocks. */
    public interface World {
        /** Nothing is seen through it. */
        boolean isOpaque(Cell cell);

        /** It fills its place, so that light can lie on it. */
        boolean isFull(Cell cell);
    }

    /** A place or a direction, not only between blocks. */
    public record Spot(double x, double y, double z) {
        public static Spot of(Cell cell) {
            return new Spot(cell.x(), cell.y(), cell.z());
        }

        public Spot plus(Spot direction, double length) {
            // Not a negative zero, which is another number than zero
            return new Spot(x + direction.x * length + 0.0, y + direction.y * length + 0.0,
                    z + direction.z * length + 0.0);
        }
    }

    /**
     * A flat piece of light, seen from its front only: its lowest left corner, and where its right, its top and its
     * front are. The distance is to the blocks, at its middle, up to 1.
     */
    public record Strip(Spot corner, Spot right, double width, Spot up, double height, Spot front, double distance) {
    }

    /** What the light of a side is on. */
    private enum Kind {
        /** The blocks beside, at the same level. */
        FLAT,
        /** The blocks in front of these. */
        WALL,
        /** Nothing: it stands in the air. */
        FIN,
        /** No light: it would be on one of the blocks, or behind glass. */
        NONE
    }

    /** What happens to the light at one end of a side. */
    private enum End {
        /** The light goes around a corner. */
        OPEN,
        /** Two lights meet in a corner. */
        CLOSED,
        /** It stops there. */
        CUT
    }

    /** Some sides in a line. The light is on the side `out` of faces which look towards `front`. */
    private record Edge(Cell from, Cell along, int length, Cell out, Cell front, boolean isFirstAxis, Kind kind,
            End start, End end) {
    }

    /** The light in as many steps as possible, up to a number of strips. */
    public static List<Strip> around(Set<Cell> cells, World world, int most) {
        List<Edge> edges = new Sides(cells, world).findAll();
        int width = 1;
        while (width < REACH && edges.size() * REACH / width > most)
            width *= 2;
        List<Strip> strips = new ArrayList<>();
        for (int near = 0; near < REACH; near += width)
            for (Edge edge : edges)
                addStrip(strips, edge, near, near + width);
        return strips.subList(0, Math.min(strips.size(), most));
    }

    private static Cell plus(Cell cell, Cell direction, int times) {
        return new Cell(cell.x() + direction.x() * times, cell.y() + direction.y() * times,
                cell.z() + direction.z() * times);
    }

    private static Cell axis(int axis, int length) {
        return new Cell(axis == 0 ? length : 0, axis == 1 ? length : 0, axis == 2 ? length : 0);
    }

    /** Finds the sides of the faces which can be seen. */
    private record Sides(Set<Cell> cells, World world) {
        List<Edge> findAll() {
            List<Edge> edges = new ArrayList<>();
            this.faces().forEach((front, faces) -> {
                int axis = front.x() != 0 ? 0 : front.y() != 0 ? 1 : 2;
                for (Cell face : faces) {
                    for (int side = 1; side <= 2; side++) {
                        this.addEdge(edges, faces, face, front, (axis + side) % 3, (axis + 3 - side) % 3, side == 1, 1);
                        this.addEdge(edges, faces, face, front, (axis + side) % 3, (axis + 3 - side) % 3, side == 1,
                                -1);
                    }
                }
            });
            return edges;
        }

        /** The blocks with nothing opaque in front of them, by the direction they look to. */
        private Map<Cell, Set<Cell>> faces() {
            Map<Cell, Set<Cell>> faces = new LinkedHashMap<>();
            for (Cell cell : cells) {
                for (int axis = 0; axis < 3; axis++) {
                    for (int side = -1; side <= 1; side += 2) {
                        Cell front = axis(axis, side);
                        Cell next = plus(cell, front, 1);
                        if (!cells.contains(next) && !world.isOpaque(next))
                            faces.computeIfAbsent(front, direction -> new LinkedHashSet<>()).add(cell);
                    }
                }
            }
            return faces;
        }

        /** The side of a face, drawn by the first face of the line. */
        private void addEdge(List<Edge> edges, Set<Cell> faces, Cell face, Cell front, int alongAxis, int outAxis,
                boolean isFirstAxis, int side) {
            Cell along = axis(alongAxis, 1);
            Cell out = axis(outAxis, side);
            Kind kind = this.kind(faces, face, front, out);
            if (kind == null || kind == Kind.NONE || this.kind(faces, plus(face, along, -1), front, out) == kind)
                return;
            int length = 1;
            while (this.kind(faces, plus(face, along, length), front, out) == kind)
                length++;
            Cell last = plus(face, along, length - 1);
            // The corner of the block which is on the line
            Cell from = new Cell(face.x() + Math.max(0, out.x() + front.x()),
                    face.y() + Math.max(0, out.y() + front.y()), face.z() + Math.max(0, out.z() + front.z()));
            edges.add(new Edge(from, along, length, out, front, isFirstAxis, kind,
                    this.end(faces, face, front, out, axis(alongAxis, -1), kind),
                    this.end(faces, last, front, out, along, kind)));
        }

        /** Nothing when this is not a side. */
        private Kind kind(Set<Cell> faces, Cell face, Cell front, Cell out) {
            Cell beside = plus(face, out, 1);
            if (!faces.contains(face) || faces.contains(beside))
                return null;
            Cell across = plus(beside, front, 1);
            if (cells.contains(across))
                return Kind.NONE;
            if (world.isFull(across))
                return Kind.WALL;
            if (world.isFull(beside))
                return Kind.FLAT;
            return world.isFull(plus(face, front, 1)) ? Kind.NONE : Kind.FIN;
        }

        private End end(Set<Cell> faces, Cell face, Cell front, Cell out, Cell direction, Kind kind) {
            Cell next = plus(face, direction, 1);
            Cell corner = plus(next, out, 1);
            if (kind == Kind.WALL)
                return End.CUT;
            if (faces.contains(corner))
                return End.CLOSED;
            // The light of the next side goes there too, unless it is not of the same kind
            if (this.kind(faces, face, front, direction) != kind)
                return End.CUT;
            return kind == Kind.FIN || world.isFull(corner) && !world.isFull(plus(corner, front, 1))
                    ? End.OPEN
                    : End.CUT;
        }
    }

    private static void addStrip(List<Strip> strips, Edge edge, int near, int far) {
        double start = reach(edge, edge.start(), near, far);
        double width = edge.length() + start + reach(edge, edge.end(), near, far);
        // In a hole of one block, the last strips have no length left
        if (width <= 0)
            return;
        Spot along = Spot.of(edge.along());
        Spot out = Spot.of(edge.out());
        Spot front = Spot.of(edge.front());
        Spot nowhere = new Spot(0, 0, 0);
        Spot up = switch (edge.kind()) {
            case FLAT -> out;
            case WALL -> front;
            // Away from the face, and seen from behind only: never in front of the block
            default -> nowhere.plus(front, 2 / FIN).plus(out, 1 / FIN);
        };
        Spot towards = switch (edge.kind()) {
            case FLAT -> front;
            case WALL -> nowhere.plus(out, -1);
            default -> nowhere.plus(front, 1 / FIN).plus(out, -2 / FIN);
        };
        Spot corner = Spot.of(edge.from()).plus(along, -start).plus(up, near / (double) PARTS);
        Spot right = cross(up, towards);
        // The other end is on the left
        if (right.x() + right.y() + right.z() < 0)
            corner = corner.plus(along, width);
        strips.add(new Strip(corner, right, width, up, (far - near) / (double) PARTS, towards,
                (near + far) / 2.0 / REACH));
    }

    /** How much longer the light is than its side, at one end. Two flat ones share the corner between them. */
    private static double reach(Edge edge, End end, int near, int far) {
        if (end == End.CUT)
            return 0;
        if (edge.kind() == Kind.FIN)
            return (end == End.OPEN ? 1 : -1) * (near + far) / 2.0 / PARTS / FIN;
        return end == End.OPEN
                ? (edge.isFirstAxis() ? far : near) / (double) PARTS
                : -(edge.isFirstAxis() ? near : far) / (double) PARTS;
    }

    /** Along the side: both are across it. */
    private static Spot cross(Spot one, Spot other) {
        Spot cross = new Spot(one.y() * other.z() - one.z() * other.y(), one.z() * other.x() - one.x() * other.z(),
                one.x() * other.y() - one.y() * other.x());
        return new Spot(Math.round(cross.x()), Math.round(cross.y()), Math.round(cross.z()));
    }
}
