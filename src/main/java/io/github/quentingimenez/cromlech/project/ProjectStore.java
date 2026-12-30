/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.Cromlech;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

/** The projects and the settings of the players, saved with the world. */
public final class ProjectStore extends SavedData {
    /** To read an old save after a change of format. */
    private static final int VERSION = 1;
    private static final Codec<ProjectStore> CODEC = RecordCodecBuilder.create(instance -> instance
            .group(Codec.INT.optionalFieldOf("version", VERSION).forGetter(store -> VERSION),
                    Project.CODEC.listOf().fieldOf("projects")
                            .forGetter(store -> new ArrayList<>(store.projects.values())),
                    Codec.unboundedMap(UUIDUtil.STRING_CODEC, PlayerSettings.CODEC).fieldOf("players")
                            .forGetter(store -> store.players))
            .apply(instance, (version, projects, players) -> new ProjectStore(projects, players)));
    private static final SavedDataType<ProjectStore> TYPE = new SavedDataType<>(Cromlech.id("projects"),
            () -> new ProjectStore(List.of(), Map.of()), CODEC, null);

    private final Map<String, Project> projects = new TreeMap<>();
    private final Map<UUID, PlayerSettings> players;

    private ProjectStore(List<Project> projects, Map<UUID, PlayerSettings> players) {
        projects.forEach(project -> this.projects.put(project.name(), project));
        this.players = new HashMap<>(players);
    }

    public static ProjectStore of(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public Collection<Project> all() {
        return Collections.unmodifiableCollection(projects.values());
    }

    public @Nullable Project get(String name) {
        return projects.get(name);
    }

    public void put(Project project) {
        projects.put(project.name(), project);
        this.setDirty();
    }

    public void remove(String name) {
        projects.remove(name);
        this.setDirty();
    }

    public PlayerSettings settings(UUID player) {
        return players.getOrDefault(player, PlayerSettings.DEFAULT);
    }

    public void setSettings(UUID player, PlayerSettings settings) {
        players.put(player, settings);
        this.setDirty();
    }
}
