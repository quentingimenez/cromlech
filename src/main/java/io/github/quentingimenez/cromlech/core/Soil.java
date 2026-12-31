/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import org.jetbrains.annotations.Nullable;

/** What has to be known about blocks to mend the ground. */
public interface Soil<B> {
    /** What the land is made of, on its own. */
    boolean isNatural(B block);

    /** The ground too, changed by somebody: a path tells how high it is, not what it is made of. */
    boolean isWorked(B block);

    /** Air, or what gives way when a block is put there: grass, snow, water. */
    boolean isOpen(B block);

    /** Also what grows on the ground and is not worth a hole in it: a flower. */
    boolean givesWay(B block);

    /** The still water or lava which is in this place, also around a plant. Nothing where it only flows. */
    @Nullable
    B liquid(B block);

    /** Whether ground can lie on it: not on the leaves of a tree. */
    boolean holds(B block);

    /** Whether it is a floor or a roof for what is under it, even a thin one: the leaves of a tree are not. */
    boolean covers(B block);

    /** The block on its own: without the snow on it, and without what is hidden in it. */
    B bare(B block);
}
