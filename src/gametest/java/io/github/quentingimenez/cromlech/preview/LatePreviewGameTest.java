/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

/** What does not fit in one tick. */
public class LatePreviewGameTest {
    private static final int SECTIONS = 10;
    private static final int SECTION = 16;
    /** Six sections at once. The two ends may be in two chunks, wherever the game puts the test: twice as many. */
    private static final int MOST_TICKS = 3;

    @GameTest
    public void aPreviewIsSentLittleByLittle(GameTestHelper helper) {
        BlockPos from = new BlockPos(1, 1, 1);
        BlockPos by = new BlockPos(2, 0, 0);
        for (int count = 0; count < SECTIONS; count++)
            helper.setBlock(from.above(count * SECTION), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(from, from.above((SECTIONS - 1) * SECTION));
        viewer.edit(Edit.move(by, false));
        long usual = Previews.nanosToShow;
        try {
            Previews.nanosToShow = 0;
            viewer.can(() -> {
                viewer.workshop().look(viewer.player, PreviewMode.AFTER);
                return null;
            });
            helper.assertTrue(Previews.isLate(viewer.player), "All at once");
            helper.assertTrue(viewer.sees(from.offset(by)).is(Blocks.STONE), "The nearest one is not first");
            BlockPos last = from.offset(by).above((SECTIONS - 1) * SECTION);
            helper.assertFalse(viewer.sees(last).is(Blocks.STONE), "The farthest one is there already");
            for (int tick = 0; tick < MOST_TICKS; tick++)
                Previews.tick(helper.getLevel().getServer());
            helper.assertFalse(Previews.isLate(viewer.player), "Still late");
            helper.assertTrue(viewer.sees(last).is(Blocks.STONE), "The farthest one never came");
        } finally {
            Previews.nanosToShow = usual;
        }
        for (int count = 0; count < SECTIONS; count++)
            helper.setBlock(from.above(count * SECTION), Blocks.AIR);
        Viewer.leave(viewer);
        helper.succeed();
    }
}
