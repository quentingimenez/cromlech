/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

/** More blocks than allowed, or than what the server may work out at once. */
public final class TooLarge extends Refusal {
    private static final long serialVersionUID = 1;

    public TooLarge(String key, Object... details) {
        super(key, details);
    }
}
