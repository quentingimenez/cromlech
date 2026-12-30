/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

/** What a player sees in place of the world. */
public enum PreviewMode {
    /** The world as it is. */
    BEFORE,
    /** The world as it would be. */
    AFTER,
    /** The world as it is, with glass where it changes. */
    CHANGES
}
