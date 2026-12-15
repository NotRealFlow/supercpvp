package com.ultimatecpvp.fight;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;

import java.util.*;
import java.util.function.Supplier;

public class BlockRollback {
    private static final BlockFace[] CARDINAL_FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private static final class SavedBlock {
        final BlockState state;
        final BlockData data;

        SavedBlock(BlockState state, BlockData data) {
            this.state = state;
            this.data = data;
        }
    }

    private final Location center;
    private final double radius;
    private final Map<Location, SavedBlock> originalStates = new LinkedHashMap<>();
    private final List<Entity> trackedEntities = new ArrayList<>();
    private final List<Supplier<Location>> dynamicAnchors = new ArrayList<>();

    private int minX, maxX, minY, maxY, minZ, maxZ;
    private boolean hasBounds = false;

    public BlockRollback(Location center, double radius) {
        this.center = center.clone();
        this.radius = Math.max(radius, 32.0);
    }

    public void addDynamicAnchor(Supplier<Location> anchorSupplier) {
        if (anchorSupplier != null) {
            dynamicAnchors.add(anchorSupplier);
        }
    }

    public void trackPlayer(Player p) {
        if (p != null) {
            addDynamicAnchor(() -> p.isValid() ? p.getLocation() : null);
        }
    }

    private static Location blockKey(Block block) {
        return new Location(block.getWorld(), block.getX(), block.getY(), block.getZ());
    }

    private void expandBounds(Location loc) {
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        if (!hasBounds) {
            minX = maxX = x;
            minY = maxY = y;
            minZ = maxZ = z;
            hasBounds = true;
        } else {
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
    }

    public boolean isInArena(Location loc) {
        if (loc == null || loc.getWorld() == null || center.getWorld() == null) return false;
        if (!loc.getWorld().equals(center.getWorld())) return false;
        double effectiveRadius = Math.max(radius + 64.0, 96.0);
        if (loc.distanceSquared(center) <= (effectiveRadius * effectiveRadius)) {
            return true;
        }
        // Also follow live fight participants wherever Ender Pearls take the combat
        double dynamicRadiusSq = 56.0 * 56.0;
        for (Supplier<Location> sup : dynamicAnchors) {
            try {
                Location anchor = sup.get();
                if (anchor != null && loc.getWorld().equals(anchor.getWorld())
                        && loc.distanceSquared(anchor) <= dynamicRadiusSq) {
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    public void recordBlock(Block block) {
        recordBlockInternal(block, true);
    }

    public void recordBlockAlways(Block block) {
        recordBlockInternal(block, false);
    }

    private void recordBlockInternal(Block block, boolean checkArena) {
        if (block == null) return;
        Location key = blockKey(block);
        if (checkArena && !isInArena(key)) return;
        if (!originalStates.containsKey(key)) {
            originalStates.put(key, new SavedBlock(block.getState(), block.getBlockData().clone()));
            expandBounds(key);
        }

        // Capture dependent surface plants, tall vegetation, gravity blocks, and wall attachments
        if (block.getType().isSolid()) {
            for (int dy = 1; dy <= 3; dy++) {
                Block above = block.getRelative(0, dy, 0);
                Material mat = above.getType();
                if (mat.isAir()) break;
                if (!mat.isSolid() || mat.hasGravity()) {
                    Location aKey = blockKey(above);
                    if (!originalStates.containsKey(aKey)) {
                        originalStates.put(aKey, new SavedBlock(above.getState(), above.getBlockData().clone()));
                        expandBounds(aKey);
                    }
                } else {
                    break;
                }
            }
            for (BlockFace face : CARDINAL_FACES) {
                Block side = block.getRelative(face);
                Material sMat = side.getType();
                if (!sMat.isAir() && !sMat.isSolid() && !side.isLiquid()) {
                    Location sKey = blockKey(side);
                    if (!originalStates.containsKey(sKey)) {
                        originalStates.put(sKey, new SavedBlock(side.getState(), side.getBlockData().clone()));
                        expandBounds(sKey);
                    }
                }
            }
        }
    }

    public void recordReplacedState(Block block, BlockState replacedState) {
        if (block == null || replacedState == null) return;
        Location key = blockKey(block);
        if (!originalStates.containsKey(key)) {
            BlockData data = replacedState.getBlockData() != null
                    ? replacedState.getBlockData().clone()
                    : replacedState.getType().createBlockData();
            originalStates.put(key, new SavedBlock(replacedState, data));
            expandBounds(key);
        }
    }

    public void recordBlocks(Collection<Block> blocks) {
        if (blocks == null) return;
        for (Block block : blocks) {
            recordBlock(block);
        }
    }

    public void trackEntity(Entity entity) {
        if (entity != null) {
            trackedEntities.add(entity);
        }
    }

    private void restoreEntry(Location loc, SavedBlock saved) {
        World world = loc.getWorld();
        if (world == null) return;
        int chunkX = loc.getBlockX() >> 4;
        int chunkZ = loc.getBlockZ() >> 4;
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            Chunk chunk = world.getChunkAt(chunkX, chunkZ);
            if (!chunk.isLoaded()) {
                chunk.load();
            }
        }
        Block liveBlock = world.getBlockAt(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        boolean updated = false;
        try {
            if (saved.state != null && saved.state.isPlaced()) {
                updated = saved.state.update(true, false);
            }
        } catch (Throwable ignored) {}
        if (!updated || liveBlock.getType() != saved.data.getMaterial()
                || !liveBlock.getBlockData().matches(saved.data)) {
            try {
                liveBlock.setBlockData(saved.data, false);
            } catch (Throwable ignored) {
                try {
                    liveBlock.setType(saved.data.getMaterial(), false);
                } catch (Throwable ignored2) {}
            }
        }
    }

    public void rollback() {
        rollback(true);
    }

    public void rollback(boolean clearHistory) {
        for (Entity tracked : trackedEntities) {
            if (tracked != null && tracked.isValid()) {
                tracked.remove();
            }
        }
        trackedEntities.clear();

        if (!originalStates.isEmpty()) {
            List<Map.Entry<Location, SavedBlock>> entries = new ArrayList<>(originalStates.entrySet());
            entries.sort(Comparator.comparingInt(e -> e.getKey().getBlockY()));

            // Pass 1: Restore solid blocks bottom-up so foundations exist before plants/air
            for (Map.Entry<Location, SavedBlock> entry : entries) {
                SavedBlock saved = entry.getValue();
                if (saved.data.getMaterial().isSolid()) {
                    restoreEntry(entry.getKey(), saved);
                }
            }

            // Pass 2: Restore non-solid / air / plant / liquid blocks (clearing placed obsidian/anchors/fire/water)
            for (Map.Entry<Location, SavedBlock> entry : entries) {
                SavedBlock saved = entry.getValue();
                if (!saved.data.getMaterial().isSolid()) {
                    restoreEntry(entry.getKey(), saved);
                }
            }

            // Pass 3: Extinguish any stray Respawn Anchor fire sitting directly above restored blocks
            for (Map.Entry<Location, SavedBlock> entry : entries) {
                Location loc = entry.getKey();
                World w = loc.getWorld();
                if (w == null) continue;
                Block above = w.getBlockAt(loc.getBlockX(), loc.getBlockY() + 1, loc.getBlockZ());
                Material aboveMat = above.getType();
                if (aboveMat == Material.FIRE || aboveMat == Material.SOUL_FIRE) {
                    Location aboveKey = blockKey(above);
                    SavedBlock origAbove = originalStates.get(aboveKey);
                    if (origAbove == null || (origAbove.data.getMaterial() != Material.FIRE
                            && origAbove.data.getMaterial() != Material.SOUL_FIRE)) {
                        above.setType(Material.AIR, false);
                    }
                }
            }

            if (clearHistory) {
                originalStates.clear();
            }
        }

        // Sweep remaining crystals, dropped items, XP orbs, and in-flight projectiles in the arena
        World world = center.getWorld();
        if (world != null) {
            double sweepRadius = Math.max(radius + 48.0, 80.0);
            sweepEntitiesNear(world, center, sweepRadius);
            if (hasBounds) {
                Location boundsCenter = new Location(world, (minX + maxX) * 0.5, (minY + maxY) * 0.5, (minZ + maxZ) * 0.5);
                double boundsRadius = Math.max(24.0, Math.hypot(maxX - minX, maxZ - minZ) * 0.5 + 16.0);
                sweepEntitiesNear(world, boundsCenter, boundsRadius);
            }
        }
    }

    private void sweepEntitiesNear(World world, Location loc, double sweepRadius) {
        for (Entity e : world.getNearbyEntities(loc, sweepRadius, sweepRadius, sweepRadius)) {
            if (e instanceof EnderCrystal || e instanceof Item
                    || e instanceof ExperienceOrb || e instanceof Projectile) {
                e.remove();
            }
        }
    }
}
