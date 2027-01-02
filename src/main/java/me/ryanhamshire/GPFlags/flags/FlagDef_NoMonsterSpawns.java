package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.WorldSettings;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.entity.Animals;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

public class FlagDef_NoMonsterSpawns extends FlagDefinition {

    // --- LOCAL CACHE ---
    // Safe because it's only used by this specific flag checker
    private Claim cachedClaim = null;
    // -------------------

    public FlagDef_NoMonsterSpawns(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEntitySpawn(CreatureSpawnEvent event) {
        LivingEntity entity = event.getEntity();
        EntityType type = entity.getType();
        SpawnReason reason = event.getSpawnReason();

        if (type == EntityType.SHULKER
                && entity.getCustomName() != null
                && entity.getCustomName().equals("PerchShopFinderHighlight")) {
            return;
        }

        // Bypass for all Special Snowball mobs (Frost Turret, Cluckpocalypse, Goat Rodeo, Snow-UFO Cow, Loot Piñata)
        if (reason == SpawnReason.CUSTOM
                && (entity.getScoreboardTags().contains("evergreen_frost_turret")
                || entity.getScoreboardTags().contains("evergreen_special_snowball_mob"))) {
            return;
        }

        if (reason == SpawnReason.BREEDING) return;
        if (reason == SpawnReason.BUCKET) return;
        if (reason == SpawnReason.EGG) return;
        if (reason == SpawnReason.SHOULDER_ENTITY) return;
        if (reason == SpawnReason.POTION_EFFECT) return;
        if (Util.isConversionReason(reason)) return;
        // Allow EssentialsX /beezooka (spawned via plugin with SpawnReason.CUSTOM)
        if (type == EntityType.BEE && reason == SpawnReason.CUSTOM) return;


        try {
            if (reason == SpawnReason.valueOf("BEEHIVE")) return;
        } catch (IllegalArgumentException ignored) {
        }

        boolean isBat = type == EntityType.BAT;
        boolean isMonster = Util.isMonster(entity);
        boolean isAnimal = entity instanceof Animals;
        boolean isWanderingTrader = type == EntityType.WANDERING_TRADER;

        if (!isBat && !(isMonster || isAnimal || isWanderingTrader)) return;
        if (reason == SpawnReason.SLIME_SPLIT) return;

        Claim hint = (cachedClaim != null && cachedClaim.inDataStore) ? cachedClaim : null;
        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(event.getLocation(), false, false, hint);
        cachedClaim = claim;

        Flag flag = this.getEffectiveFlag(claim, event.getLocation());

        if (flag != null) {
            WorldSettings settings = this.settingsManager.get(event.getEntity().getWorld());
            if (!(settings.noMonsterSpawnIgnoreSpawners && Util.isSpawnerReason(reason))) {
                event.setCancelled(true);
            }
        }
    }

    @Override
    public String getName() {
        return "NoMonsterSpawns";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.DisableMonsterSpawns);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.EnableMonsterSpawns);
    }
}