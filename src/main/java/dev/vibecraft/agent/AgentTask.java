package dev.vibecraft.agent;

import dev.vibecraft.config.PilotConfig;
import dev.vibecraft.tool.ToolException;
import dev.vibecraft.world.BuildHistory;
import dev.vibecraft.world.TickQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** One /claude request: where it runs, what it may touch, and what it has changed. */
public final class AgentTask {
    public final ServerLevel level;
    /** Where the player is; moves along when the AI teleports them. */
    public volatile BlockPos origin;
    public final Direction facing;
    public final PilotConfig config;
    public final BuildHistory history;
    public final boolean readOnly;
    private final TickQueue queue;
    private final Consumer<String> chat;
    private final SynchronousQueue<String> answers = new SynchronousQueue<>();
    private final List<Predicate<BlockPos>> extraAreas = new ArrayList<>();
    private volatile boolean cancelled;
    private volatile boolean waiting;
    public volatile String stage = "Starting";
    public volatile String activity = "thinking";
    /** The connection that is answering, for the status line. */
    public volatile String modelName = "";
    /** The request may only go to a model on this computer or home network. */
    public volatile boolean isPrivate;
    public volatile int placed;
    public volatile boolean planned;
    /** Receives what is happening right now; empty when finished. */
    public volatile Consumer<String> status = s -> { };
    /** The last item used on a block. Belts and tracks remember their first click on the stack itself. */
    public net.minecraft.world.item.ItemStack held = net.minecraft.world.item.ItemStack.EMPTY;
    /** For the picture in the world: the planned site, the block being placed and the current step's progress. */
    public volatile BlockPos siteMin, siteMax, cursor;
    public volatile int stepDone, stepTotal;
    public volatile Runnable view = () -> { };
    /** Where the player marked with the Blueprint Tablet, or null. */
    public volatile String markedArea;
    /** Who asked, or null for the console. */
    public volatile java.util.UUID playerId;
    public final long startedNanos = System.nanoTime();

    public AgentTask(ServerLevel level, BlockPos origin, Direction facing, PilotConfig config, TickQueue queue, boolean readOnly, Consumer<String> chat) {
        this.level = level;
        this.origin = origin;
        this.facing = facing;
        this.config = config;
        this.queue = queue;
        this.readOnly = readOnly;
        this.chat = chat;
        this.history = new BuildHistory(level);
    }

    /** The player who asked, while they are in the game. Server thread. */
    public net.minecraft.server.level.ServerPlayer player() { return playerId == null ? null : level.getServer().getPlayerList().getPlayer(playerId); }

    public void say(String message) { chat.accept(message); }
    public void cancel() { cancelled = true; }
    public boolean isCancelled() { return cancelled; }

    /** Runs on the server thread and waits for the result. */
    public <T> T onServer(Supplier<T> work) throws InterruptedException { return await(level.getServer().submit(work)); }

    /** Runs many small jobs spread over ticks and waits for all of them. */
    public void inTicks(List<Runnable> jobs) throws InterruptedException { inTicks(jobs, Integer.MAX_VALUE); }

    public void inTicks(List<Runnable> jobs, int pace) throws InterruptedException { await(queue.submit(jobs, this::isCancelled, pace)); }

    private <T> T await(CompletableFuture<T> future) throws InterruptedException {
        while (true) {
            try {
                return future.get(200, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (cancelled || !level.getServer().isRunning()) throw new InterruptedException();
            } catch (java.util.concurrent.CancellationException e) {
                throw new InterruptedException();
            } catch (ExecutionException e) {
                Throwable cause = e.getCause() instanceof CompletionException c && c.getCause() != null ? c.getCause() : e.getCause();
                if (cause instanceof RuntimeException r) throw r;
                throw new IllegalStateException(cause);
            }
        }
    }

    public void sleepTicks(int ticks) throws InterruptedException {
        long end = onServer(level::getGameTime) + ticks;
        long giveUp = System.nanoTime() + TimeUnit.SECONDS.toNanos(30 + ticks / 5);
        while (onServer(level::getGameTime) < end) {
            if (cancelled) throw new InterruptedException();
            if (System.nanoTime() > giveUp) return; // time stands still, e.g. after /tick freeze
            Thread.sleep(50);
        }
    }

    /** Asks the player something. Returns null when there is no answer within five minutes. */
    public String ask(String question) throws InterruptedException {
        say(question);
        waiting = true;
        try {
            for (int i = 0; i < 300 && !cancelled; i++) {
                String a = answers.poll(1, TimeUnit.SECONDS);
                if (a != null) return a;
            }
            if (cancelled) throw new InterruptedException();
            return null;
        } finally {
            waiting = false;
        }
    }

    /** @return false when no question is open */
    public boolean answer(String text) {
        try { return waiting && answers.offer(text, 500, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    public boolean isWaiting() { return waiting; }

    /** Allows interaction with (not building in) an area outside the radius, e.g. an assembled vehicle's own blocks. */
    public void allowInteraction(Predicate<BlockPos> area) { extraAreas.add(area); }

    /** Everything that changes blocks may do so only here; loads nothing. */
    public void checkBuild(BlockPos pos) {
        checkReach(pos);
        checkLoaded(pos);
    }

    private static final int MAX_SITE_CHUNKS = 1024;
    private final SiteChunks site = new SiteChunks();

    /** Loads the building site in the background, so a build can be larger than the player's view distance. */
    public void loadSite(BlockPos a, BlockPos b) throws InterruptedException {
        checkReach(a);
        checkReach(b);
        ChunkPos min = new ChunkPos(BlockPos.min(a, b)), max = new ChunkPos(BlockPos.max(a, b));
        long count = (max.x - min.x + 1L) * (max.z - min.z + 1L);
        if (count > MAX_SITE_CHUNKS) throw new ToolException("The site covers " + count + " chunks; the limit is " + MAX_SITE_CHUNKS + " (for example 500 by 500 blocks). Plan a smaller site.");
        List<ChunkPos> chunks = ChunkPos.rangeClosed(min, max).toList();
        onServer(() -> { site.hold(level, chunks); return null; });
        long giveUp = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (!onServer(() -> chunks.stream().allMatch(c -> level.getChunkSource().getChunkNow(c.x, c.z) != null))) {
            if (cancelled) throw new InterruptedException();
            if (System.nanoTime() > giveUp) throw new ToolException("Loading the site took too long. Plan a smaller site or build closer to the player.");
            Thread.sleep(200);
        }
    }

    /** Server thread. */
    public void releaseSite() { site.release(); }

    private void checkReach(BlockPos pos) {
        if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
        if (Math.abs((long) pos.getX() - origin.getX()) > config.maxRadius || Math.abs((long) pos.getZ() - origin.getZ()) > config.maxRadius)
            throw new ToolException("Position " + pos.toShortString() + " is more than " + config.maxRadius + " blocks from the player at " + origin.toShortString());
        if (level.isOutsideBuildHeight(pos))
            throw new ToolException("Position " + pos.toShortString() + " is outside the build height " + level.getMinBuildHeight() + ".." + (level.getMaxBuildHeight() - 1));
        if (!level.getWorldBorder().isWithinBounds(pos)) throw new ToolException("Position " + pos.toShortString() + " is outside the world border");
    }

    /** Loading or generating far chunks for the AI would freeze the game. */
    private void checkLoaded(BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4))
            throw new ToolException("The area around " + pos.toShortString() + " is not loaded. Work closer to the player, or include it in the site given to submit_plan, which loads it.");
    }

    public void checkRead(BoundingBox b) {
        checkRead(new BlockPos(b.minX(), b.minY(), b.minZ()));
        checkRead(new BlockPos(b.maxX(), b.maxY(), b.maxZ()));
        if (extraAreas.stream().anyMatch(p -> p.test(new BlockPos(b.minX(), b.minY(), b.minZ())))) return;
        for (int x = b.minX() >> 4; x <= b.maxX() >> 4; x++) for (int z = b.minZ() >> 4; z <= b.maxZ() >> 4; z++) checkLoaded(new BlockPos(x << 4, b.minY(), z << 4));
    }

    private int destroyed;
    private boolean destructionApproved;

    /** Asks once per request, as soon as it would destroy more blocks that were not its own than the configured limit. */
    public void confirmDestruction(int more) throws InterruptedException {
        destroyed += more;
        int limit = config.confirmRemovalAbove;
        if (limit <= 0 || destructionApproved || destroyed <= limit) return;
        if (!confirmed("This request wants to replace or remove " + destroyed + " existing blocks. Allow it? Answer yes or no.")) {
            destroyed -= more;
            throw new ToolException("The player did not allow removing that many blocks. Choose another way or stop.");
        }
        destructionApproved = true;
    }

    private boolean killingApproved;

    /** Asks once per request before a command kills many creatures, or ones the player may care about. */
    public void confirmKilling(String question) throws InterruptedException {
        if (killingApproved) return;
        if (!confirmed(question)) throw new ToolException("The player did not allow this. Choose another way or stop.");
        killingApproved = true;
    }

    private boolean confirmed(String question) throws InterruptedException {
        String a = ask(question);
        return a != null && a.strip().toLowerCase(java.util.Locale.ROOT).matches("(y|yes|s|si|s\u00ed|ok|sure|confirm|dale)[.! ]*");
    }

    public void checkInteract(BlockPos pos) {
        if (extraAreas.stream().noneMatch(p -> p.test(pos))) checkBuild(pos);
        else if (readOnly) throw new ToolException("This is an inspection. Nothing may be changed.");
    }

    public void checkRead(BlockPos pos) {
        if (extraAreas.stream().anyMatch(p -> p.test(pos))) return;
        if (Math.abs((long) pos.getX() - origin.getX()) > config.maxRadius || Math.abs((long) pos.getZ() - origin.getZ()) > config.maxRadius)
            throw new ToolException("Position " + pos.toShortString() + " is more than " + config.maxRadius + " blocks from the player");
        checkLoaded(pos);
    }
}
