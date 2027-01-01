package dev.vibecraft.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ShapesTest {
    private static final BoundingBox CUBE = new BoundingBox(10, 20, 30, 14, 24, 34); // 5 x 5 x 5

    private static Map<BlockPos, String> plan(String mode, boolean shell) { return Shapes.plan(CUBE, mode, shell, "stone", "air"); }

    @Test void boxesHaveTheRightBlocks() {
        assertEquals(125, plan("solid", false).size());
        Map<BlockPos, String> hollow = plan("hollow", false);
        assertEquals(125, hollow.size());
        assertEquals(27, hollow.values().stream().filter("air"::equals).count(), "the inside is cleared");
        assertEquals("air", hollow.get(new BlockPos(12, 22, 32)));
        Map<BlockPos, String> walls = plan("walls", false);
        assertEquals(5 * 16, walls.size());
        assertFalse(walls.containsKey(new BlockPos(12, 20, 32)), "no floor");
        assertEquals(12 * 3 + 8, plan("frame", false).size(), "twelve edges and eight corners");
    }

    @Test void roundShapesFillTheirBox() {
        Map<BlockPos, String> ball = plan("ellipsoid", false);
        assertTrue(ball.containsKey(new BlockPos(10, 22, 32)) && ball.containsKey(new BlockPos(12, 24, 32)));
        assertFalse(ball.containsKey(new BlockPos(10, 20, 30)));
        Map<BlockPos, String> tower = plan("cylinder_y", false), shell = plan("cylinder_y", true);
        for (int y = 20; y <= 24; y++) assertTrue(tower.containsKey(new BlockPos(10, y, 32)) && !tower.containsKey(new BlockPos(10, y, 30)));
        assertTrue(tower.keySet().containsAll(shell.keySet()));
        assertFalse(shell.containsKey(new BlockPos(12, 22, 32)), "a shell leaves the inside alone");
        assertTrue(plan("cylinder_x", false).containsKey(new BlockPos(10, 22, 32)) && !plan("cylinder_x", false).containsKey(new BlockPos(12, 20, 30)));
    }

    @Test void aSingleBlockIsEveryShape() {
        BoundingBox one = new BoundingBox(new BlockPos(1, 2, 3));
        for (String mode : new String[]{"solid", "hollow", "walls", "frame", "ellipsoid", "cylinder_x", "cylinder_y", "cylinder_z"})
            assertEquals(Map.of(new BlockPos(1, 2, 3), "stone"), Shapes.plan(one, mode, true, "stone", "air"), mode);
    }

    @Test void turningKeepsEveryBlockInsideTheTurnedBox() {
        BoundingBox b = new BoundingBox(0, 0, 0, 2, 0, 4); // 3 wide, 5 deep
        for (Mirror m : Mirror.values()) for (Rotation r : Rotation.values()) {
            boolean turned = r == Rotation.CLOCKWISE_90 || r == Rotation.COUNTERCLOCKWISE_90;
            Set<BlockPos> out = new HashSet<>();
            for (BlockPos p : BlockPos.betweenClosed(0, 0, 0, 2, 0, 4)) {
                BlockPos q = Shapes.transform(p, b, m, r);
                assertTrue(q.getX() >= 0 && q.getX() < (turned ? 5 : 3) && q.getZ() >= 0 && q.getZ() < (turned ? 3 : 5), m + " " + r + " " + q);
                out.add(q);
            }
            assertEquals(15, out.size(), m + " " + r);
        }
        assertEquals(new BlockPos(4, 0, 0), Shapes.transform(BlockPos.ZERO, b, Mirror.NONE, Rotation.CLOCKWISE_90));
    }
}
