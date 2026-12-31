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
}
