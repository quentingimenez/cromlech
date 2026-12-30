/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.HashMap;
import java.util.Map;

/** A small world for the tests: air everywhere else. */
final class Ground {
    final Map<Cell, Piece> pieces = new HashMap<>();

    Piece get(Cell cell) {
        return pieces.getOrDefault(cell, Piece.AIR);
    }

    void set(Cell cell, Piece piece) {
        if (piece.equals(Piece.AIR))
            pieces.remove(cell);
        else
            pieces.put(cell, piece);
    }

    void apply(ChangeSet<Piece> changes) {
        changes.changes().forEach((cell, change) -> this.set(cell, change.after()));
    }

    Map<Cell, Piece> copy() {
        return Map.copyOf(pieces);
    }
}
