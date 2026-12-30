/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import net.minecraft.network.chat.Component;

/** Something cannot be done, for a reason the player can understand. */
public class Refusal extends Exception {
    private static final long serialVersionUID = 1;

    private final String key;
    private final transient Component reason;

    public Refusal(String key, Object... details) {
        super(key, null, false, false);
        this.key = key;
        this.reason = Component.translatable("cromlech.refusal." + key, details);
    }

    public String getKey() {
        return key;
    }

    public Component getReason() {
        return reason;
    }
}
