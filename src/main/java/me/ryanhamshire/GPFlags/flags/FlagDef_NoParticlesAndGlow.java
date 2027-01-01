package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Automatically suppresses PlayerParticles and eGlow (plus vanilla glowing)
 * while a player is inside a claim/region with this flag, and restores their
 * prior particles and glow cleanly when they leave, quit, or when the flag is unset.
 */
public class FlagDef_NoParticlesAndGlow extends PlayerMovementFlagDefinition implements Listener {

    private final Set<UUID> activeInFlag = ConcurrentHashMap.newKeySet();
    private final Map<UUID, List<Object>> savedParticles = new ConcurrentHashMap<>();
    private final Map<UUID, String> savedGlow = new ConcurrentHashMap<>();
    private final Set<UUID> restoringGlow = ConcurrentHashMap.newKeySet();

    private BukkitTask enforcementTask;
    private boolean eglowListenerRegistered = false;

    public FlagDef_NoParticlesAndGlow(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public void firstTimeSetup() {
        super.firstTimeSetup();
        registerEGlowListenerIfAvailable();
        startEnforcementTask();

        // Suppress any online players already standing inside a flagged claim (e.g. after reload)
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (getFlagInstanceAtLocation(player.getLocation(), player) != null) {
                    enterFlag(player);
                }
            }
        });
    }

    public void shutdown() {
        if (this.enforcementTask != null) {
            this.enforcementTask.cancel();
            this.enforcementTask = null;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            if (activeInFlag.contains(uuid) || savedParticles.containsKey(uuid) || savedGlow.containsKey(uuid)) {
                restoreAll(player);
            }
        }
        activeInFlag.clear();
        savedParticles.clear();
        savedGlow.clear();
        restoringGlow.clear();
    }

    private void startEnforcementTask() {
        if (this.enforcementTask != null) return;
        this.enforcementTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (activeInFlag.isEmpty()) return;
                for (UUID uuid : new ArrayList<>(activeInFlag)) {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player == null || !player.isOnline()) {
                        activeInFlag.remove(uuid);
                        continue;
                    }
                    Flag current = getFlagInstanceAtLocation(player.getLocation(), player);
                    if (current == null) {
                        leaveFlag(player);
                    } else {
                        suppressActive(player);
                    }
                }
            }
        }.runTaskTimer(this.plugin, 20L, 20L);
    }

    @SuppressWarnings("unchecked")
    private void registerEGlowListenerIfAvailable() {
        if (eglowListenerRegistered) return;
        Plugin eglow = Bukkit.getPluginManager().getPlugin("eGlow");
        if (eglow == null || !eglow.isEnabled()) return;

        try {
            Class<?> rawEventClass = Class.forName("me.eplugins.eglow.api.event.GlowColorChangeEvent");
            if (!Event.class.isAssignableFrom(rawEventClass)) return;
            Class<? extends Event> eventClass = (Class<? extends Event>) rawEventClass;
            Method getPlayerMethod = rawEventClass.getMethod("getPlayer");
            Method getChatColorMethod = rawEventClass.getMethod("getChatColor");
            Method getColorMethod = rawEventClass.getMethod("getColor");

            Bukkit.getPluginManager().registerEvent(
                    eventClass,
                    this,
                    EventPriority.MONITOR,
                    (listener, event) -> {
                        if (!rawEventClass.isInstance(event)) return;
                        try {
                            Object playerObj = getPlayerMethod.invoke(event);
                            if (!(playerObj instanceof Player player)) return;
                            UUID uuid = player.getUniqueId();
                            if (restoringGlow.contains(uuid)) return;

                            Object chatColorObj = getChatColorMethod.invoke(event);
                            Object colorStrObj = getColorMethod.invoke(event);
                            if (chatColorObj == ChatColor.RESET) return;
                            if (colorStrObj instanceof String s) {
                                String trimmed = s.trim();
                                if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("none") || trimmed.equalsIgnoreCase("reset")) {
                                    return;
                                }
                            }

                            Bukkit.getScheduler().runTask(this.plugin, () -> {
                                if (!player.isOnline() || restoringGlow.contains(uuid)) return;
                                if (getFlagInstanceAtLocation(player.getLocation(), player) != null) {
                                    activeInFlag.add(uuid);
                                    suppressEGlow(player, true);
                                }
                            });
                        } catch (Throwable ignored) {}
                    },
                    this.plugin,
                    true
            );
            eglowListenerRegistered = true;
        } catch (Throwable ignored) {}
    }

    @Override
    public void onChangeClaim(@NotNull Player player, @Nullable Location from, @NotNull Location to,
                              @Nullable Claim claimFrom, @Nullable Claim claimTo,
                              @Nullable Flag flagFrom, @Nullable Flag flagTo) {
        if (flagTo != null) {
            enterFlag(player);
        } else if (flagFrom != null) {
            leaveFlag(player);
        }
    }

    @Override
    public void onFlagSet(Claim claim, String params) {
        for (Player player : Util.getPlayersIn(claim)) {
            if (getFlagInstanceAtLocation(player.getLocation(), player) != null) {
                enterFlag(player);
            }
        }
    }

    @Override
    public void onFlagUnset(Claim claim) {
        // FlagManager calls onFlagUnset right before removing the flag entry; refresh next tick
        var players = Util.getPlayersIn(claim);
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (Player player : players) {
                if (!player.isOnline()) continue;
                if (getFlagInstanceAtLocation(player.getLocation(), player) == null) {
                    leaveFlag(player);
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (getFlagInstanceAtLocation(player.getLocation(), player) == null) return;

        activeInFlag.add(player.getUniqueId());
        suppressActive(player);

        // PlayerParticles loads asynchronously on join and eGlow activates at +2t and +30t
        for (long delay : new long[]{5L, 20L, 40L}) {
            Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                if (player.isOnline() && getFlagInstanceAtLocation(player.getLocation(), player) != null) {
                    suppressActive(player);
                }
            }, delay);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (getFlagInstanceAtLocation(player.getLocation(), player) != null) {
            enterFlag(player);
        } else if (activeInFlag.contains(player.getUniqueId())) {
            leaveFlag(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        handleDisconnect(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerKick(PlayerKickEvent event) {
        handleDisconnect(event.getPlayer());
    }

    private void enterFlag(Player player) {
        registerEGlowListenerIfAvailable();
        activeInFlag.add(player.getUniqueId());
        suppressActive(player);
    }

    private void leaveFlag(Player player) {
        activeInFlag.remove(player.getUniqueId());
        restoreAll(player);
    }

    private void handleDisconnect(Player player) {
        UUID uuid = player.getUniqueId();
        activeInFlag.remove(uuid);

        // Restore saved particles back into PlayerParticles DB before its quit listener runs
        List<Object> pairs = savedParticles.remove(uuid);
        if (pairs != null && !pairs.isEmpty()) {
            restorePlayerParticles(player, pairs);
        }

        // Restore eGlow glowEffect + glowStatus before eGlow's PlayerDisconnect saves activeOnQuit
        String glowEffectName = savedGlow.remove(uuid);
        if (glowEffectName != null) {
            prepareEGlowForDisconnectSave(player, glowEffectName);
        }
    }

    private void suppressActive(Player player) {
        suppressPlayerParticles(player);
        suppressEGlow(player, false);
        if (player.isGlowing()) {
            player.setGlowing(false);
        }
    }

    private void restoreAll(Player player) {
        UUID uuid = player.getUniqueId();
        List<Object> pairs = savedParticles.remove(uuid);
        if (pairs != null && !pairs.isEmpty()) {
            restorePlayerParticles(player, pairs);
        }
        String glowEffectName = savedGlow.remove(uuid);
        if (glowEffectName != null) {
            restoreEGlow(player, glowEffectName);
        }
    }

    // -------------------------------------------------------------------------
    // PlayerParticles reflection bridge
    // -------------------------------------------------------------------------

    private void suppressPlayerParticles(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlayerParticles")) return;
        try {
            Class<?> apiClass = Class.forName("dev.esophose.playerparticles.api.PlayerParticlesAPI");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            if (api == null) return;

            Method getActive = apiClass.getMethod("getActivePlayerParticles", Player.class);
            Object result = getActive.invoke(api, player);
            if (!(result instanceof Collection<?> active) || active.isEmpty()) {
                return;
            }

            List<Object> snapshot = new ArrayList<>(active);
            // Preserve the player's pre-claim particles; if they had none saved yet, store this snapshot
            savedParticles.putIfAbsent(player.getUniqueId(), snapshot);

            Method resetActive = apiClass.getMethod("resetActivePlayerParticles", Player.class);
            resetActive.invoke(api, player);
        } catch (Throwable ignored) {}
    }

    private void restorePlayerParticles(Player player, List<Object> pairs) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlayerParticles")) return;
        try {
            Class<?> apiClass = Class.forName("dev.esophose.playerparticles.api.PlayerParticlesAPI");
            Class<?> pairClass = Class.forName("dev.esophose.playerparticles.particles.ParticlePair");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            if (api == null) return;

            Method addActive = apiClass.getMethod("addActivePlayerParticle", Player.class, pairClass);
            for (Object pair : pairs) {
                if (pair == null || !pairClass.isInstance(pair)) continue;
                try {
                    addActive.invoke(api, player, pair);
                } catch (Throwable ignored) {
                    // Ignore duplicate particle IDs or revoked permissions
                }
            }
        } catch (Throwable ignored) {}
    }

    // -------------------------------------------------------------------------
    // eGlow reflection bridge
    // -------------------------------------------------------------------------

    private void suppressEGlow(Player player, boolean updateSavedIfChanged) {
        if (!Bukkit.getPluginManager().isPluginEnabled("eGlow")) return;
        try {
            Class<?> eglowClass = Class.forName("me.eplugins.eglow.EGlow");
            Object api = eglowClass.getMethod("getAPI").invoke(null);
            if (api == null) return;

            Object eglowPlayer = api.getClass().getMethod("getEGlowPlayer", Player.class).invoke(api, player);
            if (eglowPlayer == null) return;

            boolean isGlowing = Boolean.TRUE.equals(eglowPlayer.getClass().getMethod("isGlowing").invoke(eglowPlayer));
            if (!isGlowing) return;

            Object glowEffect = eglowPlayer.getClass().getMethod("getGlowEffect").invoke(eglowPlayer);
            if (glowEffect != null) {
                Object nameObj = glowEffect.getClass().getMethod("getName").invoke(glowEffect);
                if (nameObj instanceof String effectName
                        && !effectName.isEmpty()
                        && !effectName.equalsIgnoreCase("none")) {
                    if (updateSavedIfChanged) {
                        savedGlow.put(player.getUniqueId(), effectName);
                    } else {
                        savedGlow.putIfAbsent(player.getUniqueId(), effectName);
                    }
                }
            }

            // disableGlow(false) stops glowing & resets team color while preserving glowEffect internally
            eglowPlayer.getClass().getMethod("disableGlow", boolean.class).invoke(eglowPlayer, false);
        } catch (Throwable ignored) {}
    }

    private void restoreEGlow(Player player, String effectName) {
        if (!Bukkit.getPluginManager().isPluginEnabled("eGlow")) return;
        UUID uuid = player.getUniqueId();
        restoringGlow.add(uuid);
        try {
            Class<?> eglowClass = Class.forName("me.eplugins.eglow.EGlow");
            Object api = eglowClass.getMethod("getAPI").invoke(null);
            if (api == null) return;

            Object eglowPlayer = api.getClass().getMethod("getEGlowPlayer", Player.class).invoke(api, player);
            if (eglowPlayer == null) return;

            Object effect = api.getClass().getMethod("getEGlowEffect", String.class).invoke(api, effectName);
            if (effect != null) {
                Class<?> effectClass = Class.forName("me.eplugins.eglow.data.EGlowEffect");
                eglowPlayer.getClass().getMethod("activateGlow", effectClass).invoke(eglowPlayer, effect);
            } else {
                eglowPlayer.getClass().getMethod("activateGlow").invoke(eglowPlayer);
            }
        } catch (Throwable ignored) {
        } finally {
            restoringGlow.remove(uuid);
        }
    }

    private void prepareEGlowForDisconnectSave(Player player, String effectName) {
        if (!Bukkit.getPluginManager().isPluginEnabled("eGlow")) return;
        try {
            Class<?> eglowClass = Class.forName("me.eplugins.eglow.EGlow");
            Object api = eglowClass.getMethod("getAPI").invoke(null);
            if (api == null) return;

            Object eglowPlayer = api.getClass().getMethod("getEGlowPlayer", Player.class).invoke(api, player);
            if (eglowPlayer == null) return;

            Object effect = api.getClass().getMethod("getEGlowEffect", String.class).invoke(api, effectName);
            if (effect != null) {
                Class<?> effectClass = Class.forName("me.eplugins.eglow.data.EGlowEffect");
                eglowPlayer.getClass().getMethod("setGlowEffect", effectClass).invoke(eglowPlayer, effect);
            }
            // Mark glowStatus true so eGlow's PlayerDisconnect listener saves activeOnQuit=true
            eglowPlayer.getClass().getMethod("setGlowStatus", boolean.class).invoke(eglowPlayer, true);
        } catch (Throwable ignored) {}
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT, FlagType.WORLD, FlagType.SERVER);
    }

    @Override
    public String getName() {
        return "NoParticlesAndGlow";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnableNoParticlesAndGlow);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisableNoParticlesAndGlow);
    }
}
