/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.util.CromlechPermission;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

/** Who asks for something, and what they may do. The rights are those of this very moment. */
public record Actor(NameAndId who, boolean canUse, boolean canApply, boolean canCopy, boolean canManage) {
    public static Actor of(ServerPlayer player) {
        return new Actor(player.nameAndId(), CromlechPermission.USE.isGrantedTo(player),
                CromlechPermission.APPLY.isGrantedTo(player), CromlechPermission.COPY.isGrantedTo(player),
                CromlechPermission.MANAGE.isGrantedTo(player));
    }

    public boolean canSee(Project project) {
        return canManage || project.isSeenBy(who.id());
    }

    public boolean canEdit(Project project) {
        return canManage || canUse && project.owner().equals(who.id());
    }
}
