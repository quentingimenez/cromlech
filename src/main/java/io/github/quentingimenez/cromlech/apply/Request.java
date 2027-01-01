/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.project.Project;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * What a player asks for, before anything is worked out.
 *
 * @param project
 *            as it is now, or as it was before the change to undo
 * @param entry
 *            what to undo or to do again
 */
record Request(Order.Kind kind, ServerLevel level, Project project, @Nullable Entry entry) {
    /** Why it takes the right to copy, when more things exist afterwards. To undo takes them away. */
    @Nullable
    String reasonToCopy() {
        if (kind == Order.Kind.UNDO)
            return null;
        if (project.isCopy())
            return "copy_not_allowed";
        // What fills the hole can be dug out, again and again
        return project.healsGround() ? "ground_not_allowed" : null;
    }
}
