/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gui;

import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** What a button of a window asks for. Any player can send any of them at any time: it gives no right. */
record Choice(What what, int number) {
    enum What {
        CONFIRM,
        DECLINE,
        UNDO,
        REDO
    }

    private static final String WHAT = "what";
    private static final String NUMBER = "number";

    Tag write() {
        CompoundTag tag = new CompoundTag();
        tag.putString(WHAT, what.name());
        tag.putInt(NUMBER, number);
        return tag;
    }

    static Optional<Choice> read(Optional<Tag> tag) {
        if (!(tag.orElse(null) instanceof CompoundTag answer))
            return Optional.empty();
        String wanted = answer.getStringOr(WHAT, "");
        for (What what : What.values())
            if (what.name().equals(wanted))
                return Optional.of(new Choice(what, answer.getIntOr(NUMBER, 0)));
        return Optional.empty();
    }
}
