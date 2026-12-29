package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class FlagDef_NoBlockUpdate extends FlagDefinition {

    private static final long CACHE_TTL_MS = 10_000L;
    private final FlagManager manager;
    private volatile CacheSnapshot cache;

    private static final class CacheSnapshot {
        final long version;
        final long builtAt;
        final boolean globalActive;
        final Set<String> activeWorlds;
        final Map<String, Set<Long>> chunksByWorld;

        CacheSnapshot(long version, long builtAt, boolean globalActive, Set<String> activeWorlds, Map<String, Set<Long>> chunksByWorld) {
            this.version = version;
            this.builtAt = builtAt;
            this.globalActive = globalActive;
            this.activeWorlds = activeWorlds;
            this.chunksByWorld = chunksByWorld;
        }
    }

    public FlagDef_NoBlockUpdate(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
        this.manager = manager;
    }

    private CacheSnapshot getOrRefreshCache() {
        long version = this.manager.getMutationVersion();
        long now = System.currentTimeMillis();
        CacheSnapshot snap = this.cache;
        if (snap != null && snap.version == version && (now - snap.builtAt) < CACHE_TTL_MS) {
            return snap;
        }
        synchronized (this) {
            snap = this.cache;
            if (snap != null && snap.version == version && (now - snap.builtAt) < CACHE_TTL_MS) {
                return snap;
            }
            Flag serverFlag = this.manager.getRawServerFlag("noblockupdate");
            Flag defaultFlag = this.manager.getRawDefaultFlag("noblockupdate");
            boolean globalActive = (serverFlag != null && serverFlag.getSet())
                    || (defaultFlag != null && defaultFlag.getSet());
            Set<String> activeWorlds = this.manager.getWorldNamesWithActiveFlag("noblockupdate");
            Map<String, Set<Long>> chunksByWorld = new HashMap<>();

            if (!globalActive) {
                Set<Long> claimIds = this.manager.getClaimIdsWithActiveFlag("noblockupdate");
                if (!claimIds.isEmpty() && GriefPrevention.instance != null && GriefPrevention.instance.dataStore != null) {
                    for (Claim top : GriefPrevention.instance.dataStore.getClaims()) {
                        indexClaimTree(top, claimIds, chunksByWorld);
                    }
                }
            }

            CacheSnapshot rebuilt = new CacheSnapshot(version, now, globalActive, activeWorlds, chunksByWorld);
            this.cache = rebuilt;
            return rebuilt;
        }
    }

    private void indexClaimTree(Claim claim, Set<Long> claimIds, Map<String, Set<Long>> chunksByWorld) {
        if (claim == null) return;
        if (claim.getID() != null && claimIds.contains(claim.getID())) {
            Location lesser = claim.getLesserBoundaryCorner();
            Location greater = claim.getGreaterBoundaryCorner();
            if (lesser != null && greater != null && lesser.getWorld() != null) {
                Set<Long> chunks = chunksByWorld.computeIfAbsent(lesser.getWorld().getName(), k -> new HashSet<>());
                int minCx = lesser.getBlockX() >> 4;
                int maxCx = greater.getBlockX() >> 4;
                int minCz = lesser.getBlockZ() >> 4;
                int maxCz = greater.getBlockZ() >> 4;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        chunks.add((((long) cx) << 32) | (cz & 0xFFFFFFFFL));
                    }
                }
            }
        }
        if (claim.children != null && !claim.children.isEmpty()) {
            for (Claim child : claim.children) {
                indexClaimTree(child, claimIds, chunksByWorld);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockPhysics(BlockPhysicsEvent event) {
        Block block = event.getBlock();
        CacheSnapshot snap = getOrRefreshCache();
        if (!snap.globalActive) {
            String worldName = block.getWorld().getName();
            if (!snap.activeWorlds.contains(worldName)) {
                Set<Long> chunks = snap.chunksByWorld.get(worldName);
                if (chunks == null) return;
                long chunkKey = (((long) (block.getX() >> 4)) << 32) | ((block.getZ() >> 4) & 0xFFFFFFFFL);
                if (!chunks.contains(chunkKey)) return;
            }
        }

        Flag flag = this.getFlagInstanceAtLocation(block.getLocation(), null);
        if (flag == null) return;

        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        Flag flag = this.getFlagInstanceAtLocation(event.getLocation(), null);
        if (flag == null) return;

        event.setCancelled(true);
    }

    @Override
    public String getName() {
        return "NoBlockUpdate";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnableNoBlockUpdate);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisableNoBlockUpdate);
    }
}