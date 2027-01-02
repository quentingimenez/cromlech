/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** How the points of a project make a selection. */
public enum ShapeKind implements StringRepresentable {
    /** Everything between the furthest points. */
    BOX("box"),
    /** The sides follow the blocks from point to point, and turn where they would be askew. */
    STRAIGHT("straight"),
    /** The points are the corners of a polygon seen from above, with sides which may be askew. */
    POLYGON("polygon");

    public static final Codec<ShapeKind> CODEC = StringRepresentable.fromEnum(ShapeKind::values);

    private final String name;

    ShapeKind(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
