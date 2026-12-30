/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** A straight line between two corners of blocks: the corner 0 0 0 is the lowest one of the block 0 0 0. */
public record Segment(Cell from, Cell to) {
}
