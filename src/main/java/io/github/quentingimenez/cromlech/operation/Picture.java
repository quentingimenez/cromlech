/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.preview.Cover;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.world.Content;

/** All a player sees of a project. */
record Picture(Sketch sketch, Cover cover, ChangeSet<Content> changes) {
    static Picture of(Plan plan, PreviewMode mode) {
        return new Picture(Sketch.of(plan), new Cover(plan.level(), plan.changes(), mode), plan.changes());
    }
}
