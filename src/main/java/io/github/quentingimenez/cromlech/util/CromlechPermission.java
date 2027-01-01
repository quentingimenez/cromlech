/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.util;

import io.github.quentingimenez.cromlech.Cromlech;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.permission.v1.PermissionNode;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.entity.player.Player;

/** What needs a permission, and who has it when no other mod decides. */
public enum CromlechPermission {
    /** Prepare projects: the world does not change. */
    USE("use", PermissionLevel.GAMEMASTERS),
    /** Change the world with a project, and undo it. */
    APPLY("apply", PermissionLevel.GAMEMASTERS),
    /** Change the world with a copy, which makes more of what is there. The other one is needed too. */
    COPY("copy", PermissionLevel.GAMEMASTERS),
    /** Do all of it with the projects of the others. */
    MANAGE("manage", PermissionLevel.ADMINS);

    private final PermissionNode<Boolean> node;
    private final PermissionLevel level;

    CromlechPermission(String name, PermissionLevel level) {
        this.node = PermissionNode.of(Cromlech.id(name));
        this.level = level;
    }

    public boolean isGrantedTo(Player player) {
        return player.checkPermission(node, player.getPermissionContext().permissionLevel().isEqualOrHigherThan(level));
    }

    /** For the commands. The game only takes conditions it knows. */
    public Predicate<CommandSourceStack> toRequirement() {
        return PermissionPredicates.require(node, level);
    }
}
