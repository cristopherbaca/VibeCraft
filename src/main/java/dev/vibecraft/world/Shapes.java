package dev.vibecraft.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.LinkedHashMap;
import java.util.Map;

/** Pure geometry behind the fill and copy tools. */
public final class Shapes {
    private Shapes() {}

    public static <T> Map<BlockPos, T> plan(BoundingBox b, String mode, boolean shell, T block, T air) {
        Map<BlockPos, T> out = new LinkedHashMap<>();
        for (int y = b.minY(); y <= b.maxY(); y++) for (int z = b.minZ(); z <= b.maxZ(); z++) for (int x = b.minX(); x <= b.maxX(); x++) {
            if (belongs(b, mode, shell, x, y, z)) out.put(new BlockPos(x, y, z), block);
            else if (mode.equals("hollow")) out.put(new BlockPos(x, y, z), air);
        }
        return out;
    }

    /** Whether the shape has a block here. */
    private static boolean belongs(BoundingBox b, String mode, boolean shell, int x, int y, int z) {
        boolean ex = x == b.minX() || x == b.maxX(), ey = y == b.minY() || y == b.maxY(), ez = z == b.minZ() || z == b.maxZ();
        return switch (mode) {
            case "hollow" -> ex || ey || ez;
            case "walls" -> ex || ez;
            case "frame" -> ex && ey || ey && ez || ex && ez;
            case "ellipsoid", "cylinder_x", "cylinder_y", "cylinder_z" -> inside(b, mode, x, y, z) && (!shell || onSkin(b, mode, x, y, z));
            default -> true;
        };
    }

    private static boolean onSkin(BoundingBox b, String mode, int x, int y, int z) {
        return !(inside(b, mode, x + 1, y, z) && inside(b, mode, x - 1, y, z) && inside(b, mode, x, y + 1, z)
                && inside(b, mode, x, y - 1, z) && inside(b, mode, x, y, z + 1) && inside(b, mode, x, y, z - 1));
    }

    private static boolean inside(BoundingBox b, String mode, int x, int y, int z) {
        if (!b.isInside(x, y, z)) return false;
        double dx = mode.equals("cylinder_x") ? 0 : norm(x, b.minX(), b.maxX());
        double dy = mode.equals("cylinder_y") ? 0 : norm(y, b.minY(), b.maxY());
        double dz = mode.equals("cylinder_z") ? 0 : norm(z, b.minZ(), b.maxZ());
        return dx * dx + dy * dy + dz * dz <= 1;
    }

    private static double norm(int v, int min, int max) { return (v - (min + max) / 2.0) / ((max - min + 1) / 2.0); }

    /** Position inside the result, measured from the result's lowest corner. */
    public static BlockPos transform(BlockPos p, BoundingBox b, Mirror mirror, Rotation rot) {
        int w = b.getXSpan(), d = b.getZSpan();
        int x = p.getX() - b.minX(), y = p.getY() - b.minY(), z = p.getZ() - b.minZ();
        if (mirror == Mirror.FRONT_BACK) x = w - 1 - x;
        if (mirror == Mirror.LEFT_RIGHT) z = d - 1 - z;
        return switch (rot) {
            case CLOCKWISE_90 -> new BlockPos(d - 1 - z, y, x);
            case CLOCKWISE_180 -> new BlockPos(w - 1 - x, y, d - 1 - z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z, y, w - 1 - x);
            default -> new BlockPos(x, y, z);
        };
    }
}
