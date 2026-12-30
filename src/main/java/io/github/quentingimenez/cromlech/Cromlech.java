/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cromlech implements ModInitializer {
    public static final String MOD_ID = "cromlech";
    public static final Logger LOGGER = LoggerFactory.getLogger("Cromlech");

    @Override
    public void onInitialize() {
    }

    public static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(MOD_ID, name);
    }
}
