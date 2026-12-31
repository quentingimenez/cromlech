/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import com.mojang.serialization.Codec;
import io.github.quentingimenez.cromlech.Cromlech;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.nbt.CompoundTag;

/**
 * The step of the last change of a chunk or of a decoration, saved together with it: it tells exactly what the disk
 * has.
 */
public final class Mark {
    private static final AttachmentType<Integer> LAST_STEP = AttachmentRegistry
            .createPersistent(Cromlech.id("last_step"), Codec.INT);

    private Mark() {
    }

    /** Has to be known before the first chunk is read. */
    public static void initialize() {
        // The class is loaded
    }

    public static int of(AttachmentTarget place) {
        return place.getAttachedOrElse(LAST_STEP, 0);
    }

    /** The same, as it was saved. */
    public static int in(CompoundTag saved) {
        return saved.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).getIntOr(LAST_STEP.identifier().toString(),
                0);
    }

    public static void set(AttachmentTarget place, int step) {
        place.setAttached(LAST_STEP, step);
    }
}
