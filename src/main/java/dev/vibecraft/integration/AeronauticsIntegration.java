package dev.vibecraft.integration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.world.Builder;
import dev.vibecraft.world.WorldTools;
import dev.ryanhcode.sable.api.block.BlockSubLevelLiftProvider;
import dev.ryanhcode.sable.api.block.propeller.BlockEntityPropeller;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlock;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity;
import dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueEntity;
import dev.simulated_team.simulated.util.assembly.SimAssemblyContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Create Aeronautics (Simulated, Aeronautics, Offroad) on Sable physics: gluing, checking, assembling and testing vehicles. */
public final class AeronauticsIntegration implements ModIntegration {
    /** Sable's default gravity, in blocks per second squared, used only for the estimates below. */
    private static final double GRAVITY = 11.0;

    @Override public Set<String> requires() { return Set.of("create", "sable", "simulated", "aeronautics"); }

    @Override
    public void registerActions(ActionRegistry actions) {
        ActionRegistry.Group read = actions.in("aeronautics", Permission.READ), build = actions.in("aeronautics", Permission.BUILD);
        Schema at = Schema.object().req("assembler", Schema.pos(), "Position of the placed simulated:physics_assembler");
        build.add("apply_honey_glue", "Glues all touching blocks (including diagonal edges) in the box for physics vehicles. Unlike super glue it does not affect spinning propellers. "
                + "Overlap boxes so the whole vehicle is one piece, and keep the ground out of every box.", WorldTools.box(), (t, a) -> CreateIntegration.glue(t, a, b -> new HoneyGlueEntity(t.level, b)), Trait.NEEDS_PLAN);
        read.add("analyze_vehicle", "Dry run of the real assembly search from a Physics Assembler: which blocks would become the vehicle, mass, centre of mass, lift surfaces, propellers. "
                + "Fix everything it reports before assembling. If the block count is higher than your design, the glue touches terrain.", at, AeronauticsIntegration::analyze);
        build.add("assemble_vehicle", "Pulls the Physics Assembler's lever. On success the blocks become a physics vehicle with its own block coordinates; the reply says how to convert.", at, AeronauticsIntegration::assemble, Trait.NEEDS_PLAN);
        read.add("inspect_vehicle", "Observes an assembled vehicle for some ticks: movement, tilt, mass, propeller thrust and rotation problems. Use it to verify real behaviour.",
                Schema.object().req("vehicle", Schema.string(), "Id returned by assemble_vehicle").opt("ticks", Schema.integer(1, 400), "How long to watch, default 60 (20 per second)"), AeronauticsIntegration::inspect);
    }

    private static BlockPos start(AgentTask t, BlockPos assembler) {
        BlockState s = t.level.getBlockState(assembler);
        if (!(t.level.getBlockEntity(assembler) instanceof PhysicsAssemblerBlockEntity)) throw new ToolException("There is no physics assembler at " + assembler.toShortString() + " but " + Builder.name(s));
        BlockPos start = assembler.relative(PhysicsAssemblerBlock.getStickyFacing(s));
        if (t.level.getBlockState(start).isAir()) throw new ToolException("The assembler is not attached to a block; it points at " + start.toShortString());
        return start;
    }

    private static Collection<BlockPos> search(AgentTask t, BlockPos start) {
        SimAssemblyContraption c = new SimAssemblyContraption(null, false);
        try { c.searchMovedStructure(t.level, start); }
        catch (AssemblyException e) { throw new ToolException("Assembly would fail: " + e.component.getString()); }
        return c.getBlocks();
    }

    private static JsonObject analyze(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos assembler = Json.pos(a, "assembler");
        t.checkRead(assembler);
        return t.onServer(() -> {
            Collection<BlockPos> blocks = search(t, start(t, assembler));
            double mass = 0;
            Vector3d com = new Vector3d();
            Map<String, Integer> kinds = new TreeMap<>();
            Vector3d liftCentre = new Vector3d();
            int wings = 0, fins = 0;
            BlockPos min = null, max = null;
            JsonArray propellers = new JsonArray();
            for (BlockPos p : blocks) {
                BlockState s = t.level.getBlockState(p);
                double m = PhysicsBlockPropertyHelper.getMass(t.level, p, s);
                mass += m;
                com.add((p.getX() + 0.5) * m, (p.getY() + 0.5) * m, (p.getZ() + 0.5) * m);
                kinds.merge(s.getBlock().getDescriptionId().replaceFirst("^block\\.", ""), 1, Integer::sum);
                min = min == null ? p : BlockPos.min(min, p);
                max = max == null ? p : BlockPos.max(max, p);
                if (s.getBlock() instanceof BlockSubLevelLiftProvider lift) {
                    if (lift.sable$getLiftScalar() > 0 && lift.sable$getNormal(s).getAxis() == Direction.Axis.Y) {
                        wings++;
                        liftCentre.add(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
                    } else fins++;
                }
                if (t.level.getBlockEntity(p) instanceof BlockEntityPropeller prop) propellers.add(propeller(p, prop));
            }
            if (mass > 0) com.div(mass);
            JsonObject r = Json.object("blocks", blocks.size(), "from", min, "to", max, "assembler_included", blocks.contains(assembler), "mass", mass, "weight", mass * GRAVITY,
                    "centre_of_mass", vec(com), "horizontal_lift_sails", wings, "other_sails", fins, "propellers", propellers, "block_kinds", WorldTools.counts(kinds));
            if (wings > 0) {
                r.add("centre_of_lift", vec(liftCentre.div(wings)));
                r.addProperty("estimated_takeoff_speed_blocks_per_second", Math.round(mass * GRAVITY / (0.475 * wings) * 10) / 10.0);
            }
            return r;
        });
    }

    private static JsonObject propeller(BlockPos p, BlockEntityPropeller prop) {
        return Json.object("pos", p.immutable(), "faces", prop.getBlockDirection().getName(), "running", prop.isActive(), "thrust_now", prop.getThrust(), "airflow_now", prop.getAirflow(),
                "rpm", prop instanceof KineticBlockEntity k ? k.getSpeed() : null);
    }

    private static JsonObject assemble(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos assembler = Json.pos(a, "assembler");
        t.checkBuild(assembler);
        Collection<BlockPos> found = t.onServer(() -> List.copyOf(search(t, start(t, assembler))));
        if (found.size() > t.config.maxBlocksPerCall) throw new ToolException("The vehicle would have " + found.size() + " blocks; the limit is " + t.config.maxBlocksPerCall);
        found.forEach(t::checkBuild);
        int foreign = t.onServer(() -> (int) found.stream().filter(p -> !t.history.contains(p)).count());
        if (foreign > 0 && foreign > found.size() / 2) throw new ToolException(foreign + " of the " + found.size() + " blocks were not built in this request. The glue probably touches terrain; run analyze_vehicle.");
        t.confirmDestruction(foreign);
        return t.onServer(() -> {
            Collection<BlockPos> blocks = search(t, start(t, assembler));
            if (blocks.size() != found.size()) throw new ToolException("The vehicle changed while it was being checked. Try again.");
            blocks.forEach(t.history::record);
            t.history.record(assembler);
            ServerSubLevelContainer container = SubLevelContainer.getContainer(t.level);
            if (container == null) throw new ToolException("Physics vehicles do not work in this dimension.");
            Set<UUID> known = new HashSet<>();
            for (ServerSubLevel s : container.getAllSubLevels()) known.add(s.getUniqueId());

            PhysicsAssemblerBlockEntity be = (PhysicsAssemblerBlockEntity) t.level.getBlockEntity(assembler);
            be.assembleOrDisassemble();

            ServerSubLevel vehicle = container.getAllSubLevels().stream().filter(s -> !known.contains(s.getUniqueId())).findFirst().orElse(null);
            if (vehicle == null) {
                AssemblyException e = be.getLastAssemblyException();
                throw new ToolException("The assembler did not create a vehicle" + (e == null ? "." : ": " + e.component.getString()));
            }
            UUID id = vehicle.getUniqueId();
            t.history.undoFirst(() -> {
                ServerSubLevel s = find(t, id);
                if (s != null) SubLevelContainer.getContainer(t.level).removeSubLevel(s, SubLevelRemovalReason.REMOVED);
            });
            t.allowInteraction(p -> { ServerSubLevel s = find(t, id); return s != null && contains(s, p); });

            // Locate one moved block to learn the offset between the old and new coordinates.
            BlockPos anchor = blocks.stream().findFirst().orElseThrow();
            BlockPos offset = vehicle.getPlot().getCenterBlock().subtract(anchor);
            return Json.object("vehicle", id, "blocks", blocks.size(), "mass", vehicle.getMassTracker().getMass(), "add_to_old_coordinates", offset,
                    "note", "The vehicle's blocks now live at old position + add_to_old_coordinates. Use those for use_item_on_block, set_block_setting, inspect_region and check_kinetics.");
        });
    }

    private static boolean contains(ServerSubLevel s, BlockPos p) {
        BoundingBox3ic b = s.getPlot().getBoundingBox();
        return b != null && p.getX() >= b.minX() - 1 && p.getX() <= b.maxX() + 1 && p.getY() >= b.minY() - 1 && p.getY() <= b.maxY() + 1 && p.getZ() >= b.minZ() - 1 && p.getZ() <= b.maxZ() + 1;
    }

    private static ServerSubLevel find(AgentTask t, UUID id) {
        ServerSubLevelContainer c = SubLevelContainer.getContainer(t.level);
        return c != null && c.getSubLevel(id) instanceof ServerSubLevel s && !s.isRemoved() ? s : null;
    }

    private static JsonObject inspect(AgentTask t, JsonObject a) throws InterruptedException {
        UUID id;
        try { id = UUID.fromString(a.get("vehicle").getAsString()); }
        catch (IllegalArgumentException e) { throw new ToolException("That is not a vehicle id."); }
        int ticks = Json.num(a, "ticks", 60);
        Vector3d from = new Vector3d();
        Quaterniond rotation = new Quaterniond();
        t.onServer(() -> {
            ServerSubLevel s = find(t, id);
            if (s == null) throw new ToolException("That vehicle no longer exists.");
            from.set(s.logicalPose().position());
            rotation.set(s.logicalPose().orientation());
            return null;
        });
        t.sleepTicks(ticks);
        return t.onServer(() -> {
            ServerSubLevel s = find(t, id);
            if (s == null) throw new ToolException("The vehicle broke apart or was removed while being watched.");
            Vector3d now = new Vector3d(s.logicalPose().position());
            Vector3d up = s.logicalPose().orientation().transform(new Vector3d(0, 1, 0));
            JsonArray propellers = new JsonArray();
            int kinetic = 0, turning = 0, overstressed = 0;
            BoundingBox3ic b = s.getPlot().getBoundingBox();
            for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
                var be = t.level.getBlockEntity(p);
                if (be instanceof BlockEntityPropeller prop) propellers.add(propeller(p, prop));
                if (be instanceof KineticBlockEntity k) {
                    kinetic++;
                    if (k.getSpeed() != 0) turning++;
                    if (k.isOverStressed()) overstressed++;
                }
            }
            return Json.object("position", vec(now), "moved", vec(new Vector3d(now).sub(from)), "speed_blocks_per_second", s.latestLinearVelocity.length(), "velocity", vec(s.latestLinearVelocity),
                    "tilt_degrees", Math.toDegrees(Math.acos(Math.clamp(up.y, -1, 1))), "turned_degrees_while_watching", Math.toDegrees(rotation.difference(s.logicalPose().orientation()).angle()),
                    "mass", s.getMassTracker().getMass(), "propellers", propellers, "kinetic_blocks", kinetic, "turning", turning, "overstressed", overstressed);
        });
    }

    private static JsonArray vec(org.joml.Vector3dc v) {
        JsonArray a = new JsonArray();
        for (double d : List.of(v.x(), v.y(), v.z())) a.add(Math.round(d * 100) / 100.0);
        return a;
    }

    @Override
    public void describe(BlockState state, JsonObject out, Set<String> roles) {
        BlockGetter empty = EmptyBlockGetter.INSTANCE;
        out.addProperty("physics_mass", PhysicsBlockPropertyHelper.getMass(empty, BlockPos.ZERO, state));
        if (state.getBlock() instanceof BlockSubLevelLiftProvider l) {
            roles.add("vehicle: " + (l.sable$getLiftScalar() > 0 ? "lift surface" : "drag/stabiliser surface"));
            out.addProperty("lift_factor", l.sable$getLiftScalar());
            out.addProperty("surface_faces", l.sable$getNormal(state).getName());
        }
    }
}
