/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import net.minecraft.world.item.DyeColor;

/** The color of the lines, which are made of concrete. The server does not have the pictures of the blocks. */
public final class Paint {
    private Paint() {
    }

    /** The mean color of the picture of a concrete. */
    public static int of(DyeColor color) {
        return switch (color) {
            case WHITE -> 0xCFD5D6;
            case ORANGE -> 0xE06101;
            case MAGENTA -> 0xA9309F;
            case LIGHT_BLUE -> 0x2489C7;
            case YELLOW -> 0xF1AF15;
            case LIME -> 0x5EA918;
            case PINK -> 0xD6658F;
            case GRAY -> 0x373A3E;
            case LIGHT_GRAY -> 0x7D7D73;
            case CYAN -> 0x157788;
            case PURPLE -> 0x64209C;
            case BLUE -> 0x2D2F8F;
            case BROWN -> 0x603C20;
            case GREEN -> 0x495B24;
            case RED -> 0x8E2121;
            case BLACK -> 0x080A0F;
        };
    }
}
