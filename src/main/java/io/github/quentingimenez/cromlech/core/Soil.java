/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** What has to be known about blocks to mend the ground. */
public interface Soil<B> {
    /** What the land is made of, on its own. */
    boolean isNatural(B block);

    /** The ground too, changed by somebody: a path tells how high it is, not what it is made of. */
    boolean isWorked(B block);

    /** Air, or what gives way when a block is put there: grass, snow, water. */
    boolean isOpen(B block);

    /** What fills the land up to its own level: water, but not what flows out of it. */
    boolean isLiquid(B block);

    /** Whether ground can lie on it: not on the leaves of a tree. */
    boolean holds(B block);

    /** The block on its own: without the snow on it, and without what is hidden in it. */
    B bare(B block);
}
