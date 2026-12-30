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
import io.github.quentingimenez.cromlech.core.Segment;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Lines and stones one player sees. */
final class Drawing {
    /** A border more broken than that is too much to draw: its box is enough. */
    static final int MOST_LINES = 1500;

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
