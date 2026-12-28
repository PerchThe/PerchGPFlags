package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class FlagDef_NoPotionEffects extends PlayerMovementFlagDefinition {

    private static final Map<String, String> LEGACY_EFFECT_ALIASES = new HashMap<>();

    static {
        LEGACY_EFFECT_ALIASES.put("fast_digging", "haste");
        LEGACY_EFFECT_ALIASES.put("slow_digging", "mining_fatigue");
        LEGACY_EFFECT_ALIASES.put("increase_damage", "strength");
        LEGACY_EFFECT_ALIASES.put("heal", "instant_health");
        LEGACY_EFFECT_ALIASES.put("harm", "instant_damage");
        LEGACY_EFFECT_ALIASES.put("jump", "jump_boost");
        LEGACY_EFFECT_ALIASES.put("confusion", "nausea");
        LEGACY_EFFECT_ALIASES.put("damage_resistance", "resistance");
        LEGACY_EFFECT_ALIASES.put("slow", "slowness");
    }

    private final GPFlags gpFlagsPlugin;
    private final NamespacedKey pdcKey;
    private final Set<UUID> restoringPlayers = new HashSet<>();

    public FlagDef_NoPotionEffects(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
        this.gpFlagsPlugin = plugin;
        this.pdcKey = new NamespacedKey(plugin, "paused_potion_effects");
    }

    @Nullable
    private static PotionEffectType resolveEffectType(@Nullable String rawName) {
        if (rawName == null || rawName.isEmpty()) return null;
        String lower = rawName.trim().toLowerCase(Locale.ROOT);
        String mapped = LEGACY_EFFECT_ALIASES.getOrDefault(lower, lower);

        NamespacedKey key = NamespacedKey.fromString(mapped);
        if (key != null) {
            PotionEffectType byKey = Registry.EFFECT.get(key);
            if (byKey != null) return byKey;
        }
        if (!mapped.contains(":")) {
            PotionEffectType byMc = Registry.EFFECT.get(NamespacedKey.minecraft(mapped));
            if (byMc != null) return byMc;
        }
        return null;
    }

    private static String effectKey(PotionEffectType type) {
        return type.getKey().getKey().toLowerCase(Locale.ROOT);
    }

    /**
     * Merges an incoming potion effect into the paused map without clobbering
     * a stronger (higher amplifier) or longer-duration paused effect.
     */
    private static boolean mergePausedEffect(Map<String, PotionEffect> paused, PotionEffect incoming) {
        if (incoming == null || incoming.getType().isInstant()) {
            return false;
        }
        String key = effectKey(incoming.getType());
        PotionEffect existing = paused.get(key);
        if (existing == null || isEffectStrongerOrLonger(incoming, existing)) {
            paused.put(key, incoming);
            return true;
        }
        return false;
    }

    private static boolean isEffectStrongerOrLonger(PotionEffect candidate, PotionEffect current) {
        if (candidate.getAmplifier() != current.getAmplifier()) {
            return candidate.getAmplifier() > current.getAmplifier();
        }
        if (current.getDuration() == PotionEffect.INFINITE_DURATION) {
            return false;
        }
        if (candidate.getDuration() == PotionEffect.INFINITE_DURATION) {
            return true;
        }
        return candidate.getDuration() > current.getDuration();
    }

    // --- PDC Cache Helpers ---

    private Map<String, PotionEffect> getPausedEffects(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        Map<String, PotionEffect> map = new HashMap<>();

        if (pdc.has(this.pdcKey, PersistentDataType.STRING)) {
            String data = pdc.get(this.pdcKey, PersistentDataType.STRING);
            if (data != null && !data.isEmpty()) {
                for (String part : data.split(";")) {
                    if (part.isEmpty()) continue;
                    String[] split = part.split(",");
                    if (split.length >= 6) {
                        try {
                            PotionEffectType type = resolveEffectType(split[0]);
                            if (type == null) continue;
                            int duration = Integer.parseInt(split[1]);
                            int amplifier = Integer.parseInt(split[2]);
                            boolean ambient = Boolean.parseBoolean(split[3]);
                            boolean particles = Boolean.parseBoolean(split[4]);
                            boolean icon = Boolean.parseBoolean(split[5]);
                            mergePausedEffect(map, new PotionEffect(type, duration, amplifier, ambient, particles, icon));
                        } catch (Exception ignored) {}
                    }
                }
            }
        }
        return map;
    }

    private void savePausedEffects(Player player, Map<String, PotionEffect> effects) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();

        if (effects.isEmpty()) {
            pdc.remove(this.pdcKey);
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (PotionEffect effect : effects.values()) {
            sb.append(effectKey(effect.getType())).append(",")
                    .append(effect.getDuration()).append(",")
                    .append(effect.getAmplifier()).append(",")
                    .append(effect.isAmbient()).append(",")
                    .append(effect.hasParticles()).append(",")
                    .append(effect.hasIcon()).append(";");
        }
        pdc.set(this.pdcKey, PersistentDataType.STRING, sb.toString());
    }

    private boolean blocksEffect(String parameters, PotionEffectType effectType) {
        if (parameters == null || parameters.isEmpty()) {
            return false;
        }
        if (parameters.equalsIgnoreCase("all")) {
            return true;
        }

        String targetKey = effectKey(effectType);
        for (String parameter : parameters.split("\\s+")) {
            if (parameter.equalsIgnoreCase(targetKey)) {
                return true;
            }
            PotionEffectType parsed = resolveEffectType(parameter);
            if (parsed != null && parsed.equals(effectType)) {
                return true;
            }
        }
        return false;
    }

    private void restorePausedEffects(Player player, Map<String, PotionEffect> effectsToRestore) {
        if (effectsToRestore.isEmpty()) return;
        UUID playerId = player.getUniqueId();
        restoringPlayers.add(playerId);
        try {
            for (PotionEffect effect : effectsToRestore.values()) {
                player.addPotionEffect(effect);
            }
        } finally {
            restoringPlayers.remove(playerId);
        }
    }

    /**
     * Restores any paused effects that are NOT blocked by activeFlag (or all if activeFlag is null / bypass).
     */
    private void restoreUnblockedPausedEffects(Player player, @Nullable Flag activeFlag) {
        Map<String, PotionEffect> paused = getPausedEffects(player);
        if (paused.isEmpty()) return;

        boolean bypass = player.hasPermission("gpflags.bypass.nopotioneffects");
        Map<String, PotionEffect> toRestore = new HashMap<>();

        Iterator<Map.Entry<String, PotionEffect>> it = paused.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PotionEffect> entry = it.next();
            PotionEffect effect = entry.getValue();
            if (bypass || activeFlag == null || !blocksEffect(activeFlag.parameters, effect.getType())) {
                toRestore.put(entry.getKey(), effect);
                it.remove();
            }
        }

        if (!toRestore.isEmpty()) {
            restorePausedEffects(player, toRestore);
            savePausedEffects(player, paused);
        }
    }

    // --- Core Logic ---

    @Override
    public void onFlagSet(Claim claim, String string) {
        World world = claim.getLesserBoundaryCorner().getWorld();
        if (world == null) return;

        for (Player player : world.getPlayers()) {
            if (claim.contains(Util.getInBoundsLocation(player), false, false)) {
                if (player.hasPermission("gpflags.bypass.nopotioneffects")) continue;

                Map<String, PotionEffect> pausedEffects = getPausedEffects(player);
                boolean pdcChanged = false;

                for (PotionEffect potionEffect : player.getActivePotionEffects()) {
                    PotionEffectType effectType = potionEffect.getType();

                    if (blocksEffect(string, effectType)) {
                        if (mergePausedEffect(pausedEffects, potionEffect)) {
                            pdcChanged = true;
                        }
                        player.removePotionEffect(effectType);
                    }
                }

                if (pdcChanged) {
                    savePausedEffects(player, pausedEffects);
                }
            }
        }
    }

    @Override
    public void onFlagUnset(Claim claim) {
        for (Player player : Util.getPlayersIn(claim)) {
            Flag remainingFlag = this.getFlagInstanceAtLocation(player.getLocation(), player);
            restoreUnblockedPausedEffects(player, remainingFlag);
        }
    }

    @Override
    public void onChangeClaim(Player player, Location lastLocation, Location to, Claim claimFrom, Claim claimTo,
                              @Nullable Flag flagFrom, @Nullable Flag flagTo) {
        Map<String, PotionEffect> pausedEffects = getPausedEffects(player);
        boolean pdcChanged = false;
        boolean bypass = player.hasPermission("gpflags.bypass.nopotioneffects");

        // Restore paused effects that are no longer blocked at destination
        if (!pausedEffects.isEmpty()) {
            Map<String, PotionEffect> toRestore = new HashMap<>();
            Iterator<Map.Entry<String, PotionEffect>> it = pausedEffects.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, PotionEffect> entry = it.next();
                if (bypass || flagTo == null || !blocksEffect(flagTo.parameters, entry.getValue().getType())) {
                    toRestore.put(entry.getKey(), entry.getValue());
                    it.remove();
                    pdcChanged = true;
                }
            }
            if (!toRestore.isEmpty()) {
                restorePausedEffects(player, toRestore);
            }
        }

        // Pause any currently active effects blocked by the destination flag
        if (flagTo != null && !bypass) {
            for (PotionEffect potionEffect : player.getActivePotionEffects()) {
                PotionEffectType effectType = potionEffect.getType();

                if (blocksEffect(flagTo.parameters, effectType)) {
                    if (mergePausedEffect(pausedEffects, potionEffect)) {
                        pdcChanged = true;
                    }
                    player.removePotionEffect(effectType);
                }
            }
        }

        if (pdcChanged) {
            savePausedEffects(player, pausedEffects);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Flag currentFlag = this.getFlagInstanceAtLocation(player.getLocation(), player);
        restoreUnblockedPausedEffects(player, currentFlag);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player)) return;
        Player player = (Player) entity;

        // Ignore effects being restored while leaving/changing claims or unsetting flags.
        if (restoringPlayers.contains(player.getUniqueId())) return;

        if (event.getAction() != EntityPotionEffectEvent.Action.ADDED
                && event.getAction() != EntityPotionEffectEvent.Action.CHANGED) {
            return;
        }

        Flag flag = this.getFlagInstanceAtLocation(player.getLocation(), player);
        if (flag == null) return;
        if (player.hasPermission("gpflags.bypass.nopotioneffects")) return;

        PotionEffect potionEffect = event.getNewEffect();
        if (potionEffect == null) return;

        PotionEffectType effectType = potionEffect.getType();
        if (!blocksEffect(flag.parameters, effectType)) return;

        // Cancel immediately to close the 1-tick bypass window, while preserving the stronger/longer effect in PDC.
        if (!effectType.isInstant()) {
            Map<String, PotionEffect> paused = getPausedEffects(player);
            if (mergePausedEffect(paused, potionEffect)) {
                savePausedEffects(player, paused);
            }
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        restoringPlayers.remove(player.getUniqueId());

        Map<String, PotionEffect> paused = getPausedEffects(player);
        if (!paused.isEmpty()) {
            paused.clear();
            savePausedEffects(player, paused);
        }
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.SpecifyPotionEffectName));
        }
        if (parameters.equalsIgnoreCase("all")) {
            return new SetFlagResult(true, this.getSetMessage(parameters));
        }
        for (String s : parameters.split("\\s+")) {
            PotionEffectType pet = resolveEffectType(s);
            if (pet == null) {
                return new SetFlagResult(false, new MessageSpecifier(Messages.NotValidPotionName, s));
            }
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "NoPotionEffects";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnabledNoPotionEffects, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisabledNoPotionEffects);
    }
}