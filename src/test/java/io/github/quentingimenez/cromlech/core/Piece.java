/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.Set;

/** A block of the tests: its name, the side it faces and what it holds. */
record Piece(String name, int facing, String items) {
    static final Piece AIR = new Piece("air", 0, "");
    private static final Set<String> CONTAINERS = Set.of("chest", "barrel");
    static final Palette<Piece> PALETTE = new Palette<>() {
        @Override
        public Piece air() {
            return AIR;
        }

        @Override
        public boolean isAir(Piece piece) {
            return piece.equals(AIR);
        }

        @Override
        public Piece turned(Piece piece, Motion motion) {
            if (piece.equals(AIR))
                return AIR;
            int mirrored = motion.isMirrored() ? Math.floorMod(-piece.facing, 4) : piece.facing;
            return new Piece(piece.name, (mirrored + motion.turns()) % 4, piece.items);
        }

        @Override
        public boolean matches(Piece one, Piece other) {
            return one.name.equals(other.name) && one.facing == other.facing;
        }

        @Override
        public boolean holdsItems(Piece piece) {
            return !piece.items.isEmpty();
        }

        @Override
        public boolean canHold(Piece piece) {
            return CONTAINERS.contains(piece.name);
        }

        @Override
        public Piece emptied(Piece piece) {
            return new Piece(piece.name, piece.facing, "");
        }

        @Override
        public boolean isSameBlock(Piece one, Piece other) {
            return one.name.equals(other.name);
        }

        @Override
        public boolean canTakeFrom(Piece piece, Piece other) {
            return this.isSameBlock(piece, other);
        }

        @Override
        public boolean pushes(Piece piece) {
            return piece.name.equals("piston") || piece.name.equals("head");
        }

        @Override
        public Piece pushed(Piece piece) {
            return this.pushes(piece) && !piece.items.isEmpty() ? of(piece.items) : piece;
        }

        /** The head of a piston is to the east of it. */
        @Override
        public Cell rest(Piece piece) {
            return piece.name.equals("head") ? new Cell(-1, 0, 0) : null;
        }

        @Override
        public Piece withDataOf(Piece piece, Piece data) {
            return new Piece(piece.name, piece.facing, data.items);
        }
    };

    static Piece of(String name) {
        return new Piece(name, 0, "");
    }
}
