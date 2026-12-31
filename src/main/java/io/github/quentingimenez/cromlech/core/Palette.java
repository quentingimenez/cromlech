/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** What a plan has to know about blocks, whatever a block is. */
public interface Palette<B> {
    B air();

    boolean isAir(B block);

    /** The block as the building turns or is mirrored. */
    B turned(B block, Motion motion);

    /** Whether both look the same: what they hold does not matter. */
    boolean matches(B one, B other);

    /** Something would be lost with the block. */
    boolean holdsItems(B block);

    /** The block without what it holds. */
    B emptied(B block);

    boolean isSameBlock(B one, B other);

    /** The block, holding what another one holds. */
    B withDataOf(B block, B data);
}
