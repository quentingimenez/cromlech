/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.operation.Refusal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** The blocks a selection leaves alone: names, or tags which start with #. */
public final class BlockFilter {
    private final Set<Block> blocks = new HashSet<>();
    private final Set<TagKey<Block>> tags = new HashSet<>();

    public BlockFilter(List<String> names) {
        for (String name : names) {
            Identifier id = Identifier.tryParse(name.startsWith("#") ? name.substring(1) : name);
            // The mod of a block may be gone since
            if (id != null && name.startsWith("#"))
                tags.add(TagKey.create(Registries.BLOCK, id));
            else if (id != null)
                BuiltInRegistries.BLOCK.getOptional(id).ifPresent(blocks::add);
        }
    }

    public boolean test(BlockState state) {
        return blocks.contains(state.getBlock()) || tags.stream().anyMatch(state::is);
    }

    /** The full name of a block or a tag which exists. */
    public static String check(String name) throws Refusal {
        boolean isTag = name.startsWith("#");
        Identifier id = Identifier.tryParse(isTag ? name.substring(1) : name);
        if (id == null || !(isTag
                ? BuiltInRegistries.BLOCK.get(TagKey.create(Registries.BLOCK, id)).isPresent()
                : BuiltInRegistries.BLOCK.containsKey(id)))
            throw new Refusal("unknown_block", name);
        return (isTag ? "#" : "") + id;
    }
}
