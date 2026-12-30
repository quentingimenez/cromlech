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
import java.util.function.Predicate;

/**
 * A light around some blocks, on the faces which can be seen: it starts from their sides and fades away from them.
 * Nothing is on the blocks themselves, and blocks side by side have one light around them all.
 */
public final class Halo {
    /** In a block. */
    public static final int PARTS = 16;
    /** Half a block: two lights never meet. */
    public static final int REACH = PARTS / 2;

    private Halo() {
    }

    /** One side of a layer of blocks. The axes are x, y, z, and the two others follow it in this order. */
    public record Plane(int axis, boolean isUp, int layer) {
    }

    /** A strip of light on a plane, in parts of blocks. The distance is to the blocks, at its middle, up to 1. */
    public record Strip(Plane plane, int fromU, int toU, int fromV, int toV, double distance) {
    }

    /** A straight side of the faces of a plane, and what is after each end: more light, or a face. */
    private record Edge(Plane plane, boolean isAlongU, int out, int side, int from, int to, boolean isFromOpen,
            boolean isToOpen) {
    }

    /** The light in as many steps as possible, up to a number of strips. */
    public static List<Strip> around(Set<Cell> cells, Predicate<Cell> isOpaque, int most) {
        List<Edge> edges = new ArrayList<>();
        faces(cells, isOpaque).forEach((plane, faces) -> addEdges(edges, plane, faces));
        int width = 1;
        while (width < REACH && edges.size() * REACH / width > most)
            width *= 2;
        List<Strip> strips = new ArrayList<>();
        for (int near = 0; near < REACH; near += width)
            for (Edge edge : edges)
                addStrip(strips, edge, near, near + width);
        return strips.subList(0, Math.min(strips.size(), most));
    }

    /** The faces with nothing opaque in front of them. */
    private static Map<Plane, Set<Column>> faces(Set<Cell> cells, Predicate<Cell> isOpaque) {
        Map<Plane, Set<Column>> faces = new LinkedHashMap<>();
        for (Cell cell : cells) {
            int[] at = {cell.x(), cell.y(), cell.z()};
            for (int axis = 0; axis < 3; axis++) {
                for (int side = 0; side <= 1; side++) {
                    int[] front = at.clone();
                    front[axis] += 2 * side - 1;
                    Cell next = new Cell(front[0], front[1], front[2]);
                    if (!cells.contains(next) && !isOpaque.test(next))
                        faces.computeIfAbsent(new Plane(axis, side == 1, at[axis] + side),
                                plane -> new LinkedHashSet<>()).add(new Column(at[(axis + 1) % 3], at[(axis + 2) % 3]));
                }
            }
        }
        return faces;
    }

    private static void addEdges(List<Edge> edges, Plane plane, Set<Column> faces) {
        for (Column face : faces) {
            for (int out = -1; out <= 1; out += 2) {
                addEdge(edges, plane, faces, face, true, out);
                addEdge(edges, plane, faces, face, false, out);
            }
        }
    }

    /** The side of a face, drawn by the first face of the line. */
    private static void addEdge(List<Edge> edges, Plane plane, Set<Column> faces, Column face, boolean isAlongU,
            int out) {
        int du = isAlongU ? 1 : 0;
        int dv = 1 - du;
        if (!isEdge(faces, face, isAlongU, out) || isEdge(faces, face.plus(-du, -dv), isAlongU, out))
            return;
        int length = 1;
        while (isEdge(faces, face.plus(du * length, dv * length), isAlongU, out))
            length++;
        int from = isAlongU ? face.x() : face.z();
        int side = (isAlongU ? face.z() : face.x()) + (out + 1) / 2;
        Column beside = face.plus(dv * out, du * out);
        edges.add(new Edge(plane, isAlongU, out, side, from, from + length, !faces.contains(beside.plus(-du, -dv)),
                !faces.contains(beside.plus(du * length, dv * length))));
    }

    private static boolean isEdge(Set<Column> faces, Column face, boolean isAlongU, int out) {
        return faces.contains(face) && !faces.contains(isAlongU ? face.plus(0, out) : face.plus(out, 0));
    }

    /** The strips of two edges share the corner between them: the one along u takes the corner itself. */
    private static void addStrip(List<Strip> strips, Edge edge, int near, int far) {
        int open = edge.isAlongU() ? far : near;
        int closed = edge.isAlongU() ? near : far;
        int from = edge.from() * PARTS + (edge.isFromOpen() ? -open : closed);
        int to = edge.to() * PARTS + (edge.isToOpen() ? open : -closed);
        // In a hole of one block, the last strips have no length left
        if (from >= to)
            return;
        int side = edge.side() * PARTS;
        int low = Math.min(side + edge.out() * near, side + edge.out() * far);
        int high = low + far - near;
        double distance = (near + far) / 2.0 / REACH;
        strips.add(edge.isAlongU()
                ? new Strip(edge.plane(), from, to, low, high, distance)
                : new Strip(edge.plane(), low, high, from, to, distance));
    }
}
