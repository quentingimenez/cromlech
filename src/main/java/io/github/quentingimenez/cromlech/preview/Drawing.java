/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.DisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.TextDisplayElement;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Halo;
import io.github.quentingimenez.cromlech.core.Segment;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Lines and stones one player sees. */
final class Drawing {
    /** A border more broken than that is too much to draw: its box is enough. */
    static final int MOST_LINES = 1500;

    private static final int MOST_STRIPS = 1500;
    /** The opacity right against the blocks. */
    private static final int BRIGHTEST = 255;
    private static final double FADING = 1.5;
    /** A light right on the blocks would flicker. */
    private static final float ABOVE = 0.01f;
    /** The background of one space, in blocks, and how much of it is on the left of its entity. */
    private static final float PANEL_WIDTH = 0.125f;
    private static final float PANEL_LEFT = 0.05f;
    private static final float PANEL_HEIGHT = 0.25f;

    private static final float THICKNESS = 0.08f;
    private static final float VIEW_RANGE = 6;
    private static final Vector3f STONE = new Vector3f(0.4f, 1.1f, 0.3f);

    private final ElementHolder holder = new ElementHolder();
    private final Vec3 origin;

    Drawing(BlockPos origin) {
        this.origin = Vec3.atLowerCornerOf(origin);
    }

    private void add(DisplayElement element, double x, double y, double z) {
        element.setBrightness(new Brightness(15, 15));
        element.setViewRange(VIEW_RANGE);
        element.setOffset(new Vec3(x, y, z).subtract(origin));
        holder.addElement(element);
    }

    void addLines(List<Segment> lines, DyeColor color) {
        for (Segment line : lines) {
            Cell from = line.from();
            Cell length = line.to().minus(from);
            BlockDisplayElement beam = new BlockDisplayElement(Blocks.CONCRETE.pick(color).defaultBlockState());
            beam.setScale(new Vector3f(length.x() + THICKNESS, length.y() + THICKNESS, length.z() + THICKNESS));
            // Around the edge, half out of the blocks
            beam.setTranslation(new Vector3f(-THICKNESS / 2));
            this.add(beam, from.x(), from.y(), from.z());
        }
    }

    /** A standing stone with its number, on the block which was chosen. */
    void addPoint(BlockPos pos, int number, boolean isHeld) {
        BlockDisplayElement stone = new BlockDisplayElement(
                (isHeld ? Blocks.GOLD_BLOCK : Blocks.STONE).defaultBlockState());
        stone.setScale(STONE);
        stone.setTranslation(new Vector3f(-STONE.x / 2, 0, -STONE.z / 2));
        this.add(stone, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
        TextDisplayElement text = new TextDisplayElement(Component.literal(Integer.toString(number)));
        text.setBillboardMode(Display.BillboardConstraints.CENTER);
        this.add(text, pos.getX() + 0.5, pos.getY() + 2.3, pos.getZ() + 0.5);
    }

    /** A light around blocks, which keep their own colors. */
    void addHalo(Set<Cell> cells, Predicate<Cell> isOpaque, int color) {
        for (Halo.Strip strip : Halo.around(cells, isOpaque, MOST_STRIPS)) {
            double fade = Math.pow(1 - strip.distance(), FADING);
            this.addStrip(strip, color | (int) (fade * BRIGHTEST) << 24);
        }
    }

    /** The background of a text is the only thing of the game with any color and any opacity. */
    private void addStrip(Halo.Strip strip, int color) {
        TextDisplayElement panel = new TextDisplayElement(Component.literal(" "));
        panel.setBackground(color);
        Halo.Plane plane = strip.plane();
        Vector3f front = new Vector3f().setComponent(plane.axis(), plane.isUp() ? 1 : -1);
        Vector3f u = new Vector3f().setComponent((plane.axis() + 1) % 3, 1);
        Vector3f v = new Vector3f().setComponent((plane.axis() + 2) % 3, 1);
        float fromU = strip.fromU() / (float) Halo.PARTS;
        float toU = strip.toU() / (float) Halo.PARTS;
        float fromV = strip.fromV() / (float) Halo.PARTS;
        float toV = strip.toV() / (float) Halo.PARTS;
        if (plane.isUp())
            this.addPanel(panel, front, u, fromU, toU, v, fromV, toV, plane.layer());
        else
            // Seen from the other side, so that its right and its top are swapped
            this.addPanel(panel, front, v, fromV, toV, u, fromU, toU, plane.layer());
    }

    private void addPanel(TextDisplayElement panel, Vector3f front, Vector3f right, float left, float toRight,
            Vector3f up, float bottom, float top, int layer) {
        float width = (toRight - left) / PANEL_WIDTH;
        // The entity is near its panel: it is not shown from too far away from itself
        Vector3f place = new Vector3f(front).absolute().mul(layer).fma(left, right).fma(bottom, up);
        panel.setLeftRotation(new Quaternionf().setFromNormalized(new Matrix3f(right, up, front)));
        panel.setScale(new Vector3f(width, (top - bottom) / PANEL_HEIGHT, 1));
        panel.setTranslation(new Vector3f(front).mul(ABOVE).fma(width * PANEL_LEFT, right));
        this.add(panel, place.x, place.y, place.z);
    }

    void show(ServerPlayer player) {
        ManualAttachment attachment = new ManualAttachment(holder, player.level(), () -> origin);
        attachment.updateTracking(player.connection);
        holder.startWatching(player);
    }

    void remove() {
        holder.destroy();
    }

    int size() {
        return holder.getElements().size();
    }
}
