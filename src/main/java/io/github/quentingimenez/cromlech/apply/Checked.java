/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.world.Scene;
import org.jetbrains.annotations.Nullable;

/**
 * An order, and why it cannot be carried out.
 *
 * @param refusal
 *            nothing when it can
 */
public record Checked(Order order, @Nullable Refusal refusal) {
    static Checked of(Order order, Scene scene) {
        try {
            order.check(scene);
            return new Checked(order, null);
        } catch (Refusal refusal) {
            return new Checked(order, refusal);
        }
    }

    Order orRefuse() throws Refusal {
        if (refusal != null)
            throw refusal;
        return order;
    }
}
