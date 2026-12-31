package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.FlightManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.TextMode;
import me.ryanhamshire.GPFlags.util.MessagingUtil;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.events.ClaimDeletedEvent;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FlagDef_AllowFlyForEveryone extends FlagDefinition {

    private static final String FLAG_NAME = "AllowFlyForEveryone";

    private static final String[] PERMS = {
            "claimfly.fly", "claimfly.bypass",
            "claimflight.fly", "claimflight.bypass"
    };

    private static volatile FlagDef_AllowFlyForEveryone activeInstance;

    private final LuckPerms lp;
    private final GPFlags plugin;
    private final NamespacedKey grantedFlightKey;
    private final BukkitTask periodicTask;

    private final ConcurrentHashMap<UUID, Boolean> inAreaState = new ConcurrentHashMap<>();
    // Tracks players whose allowFlight was granted *solely* by AllowFlyForEveryone.
    // Players who already had /fly (or Creative/Spectator/gpflags.bypass.fly) are NEVER placed here.
    private final Set<UUID> grantedFlight = ConcurrentHashMap.newKeySet();
    // Tracks ONLY the transient LuckPerms permission keys added by this flag per player.
    // Persistent LuckPerms nodes (u.data()) are NEVER modified or deleted.
    private final ConcurrentHashMap<UUID, Set<String>> grantedTransientPerms = new ConcurrentHashMap<>();

    public FlagDef_AllowFlyForEveryone(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
        this.plugin = plugin;
        this.grantedFlightKey = new NamespacedKey(plugin, "allow_fly_everyone_granted");
        LuckPerms resolvedLp = null;
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
                resolvedLp = LuckPermsProvider.get();
            }
        } catch (Throwable ignored) {
        }
        this.lp = resolvedLp;
        activeInstance = this;

        Bukkit.getPluginManager().registerEvents(new ClaimFlyListener(), plugin);

        for (Player p : Bukkit.getOnlinePlayers()) {
            evaluatePlayer(p, p.getLocation(), true);
        }

        this.periodicTask = new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    evaluatePlayer(p, p.getLocation(), false);
                }
            }
        }.runTaskTimer(plugin, 200L, 200L);
    }

    public void shutdown() {
        if (this.periodicTask != null) {
            this.periodicTask.cancel();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            revokeTransientPerms(p);
        }
        inAreaState.clear();
        grantedTransientPerms.clear();
        // Keep PDC markers on players currently inside claims so if the flag is removed while offline/restarting,
        // onJoin cleans up any leftover allowFlight cleanly.
        grantedFlight.clear();
    }

    @Override
    public void onFlagSet(Claim claim, String param) {
        for (Player p : Util.getPlayersIn(claim)) {
            evaluatePlayer(p, p.getLocation(), true);
        }
    }

    @Override
    public void onFlagUnset(Claim claim) {
        for (Player p : Util.getPlayersIn(claim)) {
            evaluatePlayer(p, p.getLocation(), true);
        }
    }

    @Override
    public String getName() {
        return FLAG_NAME;
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.AllowFlyForEveryoneEnabled);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.AllowFlyForEveryoneDisabled);
    }

    /**
     * Used by FlightManager to decide whether AllowFlyForEveryone is the source of a player's flight.
     * Returns false for players who already had flight independently (e.g., /fly or claimflight.*) so
     * FlightManager will NOT strip their legitimate /fly when leaving the claim.
     */
    public static boolean letPlayerFly(Player player, Location location, Claim claim) {
        if (player == null || location == null) return false;

        Claim checkedClaim = claim;
        if (checkedClaim == null) checkedClaim = GriefPrevention.instance.dataStore.getClaimAt(location, true, null);
        if (checkedClaim == null) return false;

        Location flagLocation = clampLocationY(location);
        Flag flag = GPFlags.getInstance().getFlagManager().getEffectiveFlag(flagLocation, FLAG_NAME, checkedClaim);
        if (flag == null) return false;

        FlagDef_AllowFlyForEveryone inst = activeInstance;
        if (inst != null && player.getAllowFlight() && !inst.isGrantedByFlag(player)) {
            // Player already had /fly before entering — do not claim ownership of their flight state.
            return false;
        }
        return true;
    }

    private boolean isGrantedByFlag(Player player) {
        if (player == null) return false;
        return grantedFlight.contains(player.getUniqueId())
                || player.getPersistentDataContainer().has(grantedFlightKey, PersistentDataType.BYTE);
    }

    private void markPdcGranted(Player player) {
        player.getPersistentDataContainer().set(grantedFlightKey, PersistentDataType.BYTE, (byte) 1);
    }

    private boolean clearPdcGranted(Player player) {
        if (player.getPersistentDataContainer().has(grantedFlightKey, PersistentDataType.BYTE)) {
            player.getPersistentDataContainer().remove(grantedFlightKey);
            return true;
        }
        return false;
    }

    private static boolean inFlyArea(Location loc) {
        if (loc == null || loc.getWorld() == null) return false;

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(loc, true, null);
        if (claim == null) return false;

        Location flagLocation = clampLocationY(loc);
        return GPFlags.getInstance().getFlagManager().getEffectiveFlag(flagLocation, FLAG_NAME, claim) != null;
    }

    private static boolean isProtectedGamemodeOrBypass(Player p) {
        if (p.hasPermission("gpflags.bypass.fly")) return true;
        GameMode mode = p.getGameMode();
        return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
    }

    private static Location clampLocationY(Location loc) {
        World world = loc.getWorld();
        if (world == null) return loc;

        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight() - 1;
        double y = loc.getY();

        if (y < minY) y = minY;
        if (y > maxY) y = maxY;

        return new Location(world, loc.getX(), y, loc.getZ(), loc.getYaw(), loc.getPitch());
    }

    private void evaluatePlayer(Player p, Location loc, boolean forceCheck) {
        if (p == null || !p.isOnline() || loc == null || loc.getWorld() == null) return;

        UUID uuid = p.getUniqueId();
        boolean inArea = inFlyArea(loc);
        Boolean prev = inAreaState.put(uuid, inArea);
        boolean areaChanged = prev == null || prev != inArea;

        if (!forceCheck && !areaChanged) {
            return;
        }

        if (inArea) {
            handleEnterArea(p, loc);
        } else {
            handleLeaveArea(p, loc);
        }
    }

    private void handleEnterArea(Player p, Location loc) {
        UUID uuid = p.getUniqueId();

        // Respect NoFlight if it overrides flight at this location
        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(loc, true, null);
        if (!FlagDef_NoFlight.letPlayerFly(p, loc, claim)) {
            handleLeaveArea(p, loc);
            return;
        }

        // Grant only transient LuckPerms nodes for permissions the player doesn't already hold
        grantTransientPermsIfNeeded(p);

        if (isProtectedGamemodeOrBypass(p)) {
            return;
        }

        // Only take ownership of flight if the player did NOT already have /fly enabled,
        // or if we already owned their flight (e.g. relog inside claim).
        boolean alreadyOwned = isGrantedByFlag(p);
        if (!p.getAllowFlight() || alreadyOwned) {
            grantedFlight.add(uuid);
            markPdcGranted(p);

            if (!p.getAllowFlight()) {
                p.setAllowFlight(true);
                MessagingUtil.sendMessage(p, TextMode.Success, Messages.EnterFlightEnabled);
            }
        }
    }

    private void handleLeaveArea(Player p, Location loc) {
        UUID uuid = p.getUniqueId();

        // Always remove ONLY the transient LuckPerms nodes we added (never touch persistent nodes!)
        revokeTransientPerms(p);

        boolean hadFlagFlight = grantedFlight.remove(uuid);
        boolean hadPdcFlagFlight = clearPdcGranted(p);
        boolean lacksNativeFly = !p.hasPermission("essentials.fly");

        // If AllowFlyForEveryone never granted this player's flight AND they have native /fly, NEVER touch their /fly!
        if (!hadFlagFlight && !hadPdcFlagFlight && !lacksNativeFly) {
            return;
        }

        if (isProtectedGamemodeOrBypass(p)) {
            return;
        }

        // Check if another GPFlags flight flag (OwnerFly / OwnerMemberFly / another AllowFlyForEveryone)
        // allows flight at the destination before turning flight off.
        Claim destClaim = GriefPrevention.instance.dataStore.getClaimAt(loc, true, null);
        if (FlagDef_OwnerMemberFly.letPlayerFly(p, loc, destClaim)
                || FlagDef_OwnerFly.letPlayerFly(p, loc, destClaim)
                || inFlyArea(loc)) {
            return;
        }

        if (p.getAllowFlight()) {
            MessagingUtil.sendMessage(p, TextMode.Err, Messages.CantFlyHere);
            p.setFlying(false);
            p.setAllowFlight(false);
            FlightManager.considerForFallImmunity(p);
        }

        // Re-verify 1 tick later to defeat Essentials world-change-preserve-flying or teleport-tick races
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || isProtectedGamemodeOrBypass(p)) return;
            Location cur = p.getLocation();
            if (inFlyArea(cur)) return;
            Claim curClaim = GriefPrevention.instance.dataStore.getClaimAt(cur, true, null);
            if (FlagDef_OwnerMemberFly.letPlayerFly(p, cur, curClaim)
                    || FlagDef_OwnerFly.letPlayerFly(p, cur, curClaim)) {
                return;
            }
            if (!p.hasPermission("essentials.fly") && p.getAllowFlight()) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        });
    }

    private void grantTransientPermsIfNeeded(Player p) {
        if (lp == null) return;
        UUID uuid = p.getUniqueId();

        // Determine which perms the player does NOT already have natively
        Set<String> missing = new HashSet<>();
        for (String perm : PERMS) {
            if (!p.hasPermission(perm)) {
                missing.add(perm);
            }
        }
        if (missing.isEmpty()) {
            return;
        }

        Set<String> tracked = grantedTransientPerms.computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        Set<String> toAdd = new HashSet<>();
        for (String perm : missing) {
            if (tracked.add(perm)) {
                toAdd.add(perm);
            }
        }
        if (toAdd.isEmpty()) {
            return;
        }

        lp.getUserManager().loadUser(uuid).thenAcceptAsync(u -> {
            // Guard against async race: player may have already left the area
            if (!Boolean.TRUE.equals(inAreaState.get(uuid))) {
                Set<String> cur = grantedTransientPerms.get(uuid);
                if (cur != null) cur.removeAll(toAdd);
                return;
            }

            for (String perm : toAdd) {
                u.transientData().add(Node.builder(perm).value(true).build());
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) p.recalculatePermissions();
            });
        });
    }

    private void revokeTransientPerms(Player p) {
        if (lp == null || p == null) return;
        UUID uuid = p.getUniqueId();

        Set<String> toRemove = grantedTransientPerms.remove(uuid);
        if (toRemove == null || toRemove.isEmpty()) {
            return;
        }

        Set<String> lowerTargets = new HashSet<>();
        for (String perm : toRemove) {
            lowerTargets.add(perm.toLowerCase(Locale.ROOT));
        }

        // Remove transient permissions synchronously when user is already loaded (eliminates async teleport race!)
        var loadedUser = lp.getUserManager().getUser(uuid);
        if (loadedUser != null) {
            loadedUser.transientData().clear(n -> lowerTargets.contains(n.getKey().toLowerCase(Locale.ROOT)));
            if (p.isOnline()) p.recalculatePermissions();
            return;
        }

        lp.getUserManager().loadUser(uuid).thenAcceptAsync(u -> {
            // ONLY clear transientData() for the exact permissions we transiently added.
            // NEVER modify or delete persistent u.data() nodes!
            u.transientData().clear(n -> lowerTargets.contains(n.getKey().toLowerCase(Locale.ROOT)));

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) p.recalculatePermissions();
            });
        });
    }

    private void handleDisconnect(Player p) {
        if (p == null) return;
        UUID uuid = p.getUniqueId();
        inAreaState.remove(uuid);
        revokeTransientPerms(p);

        boolean hadFlagFlight = grantedFlight.remove(uuid);
        boolean hadPdc = clearPdcGranted(p);
        if ((hadFlagFlight || hadPdc) && !isProtectedGamemodeOrBypass(p)) {
            // Disable transient flag flight cleanly on disconnect so it can never leak on relog
            if (p.getAllowFlight()) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
        }
    }

    private final class ClaimFlyListener implements Listener {

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onMove(PlayerMoveEvent e) {
            if (e.getTo() == null) return;

            if (e.getFrom().getBlockX() == e.getTo().getBlockX()
                    && e.getFrom().getBlockY() == e.getTo().getBlockY()
                    && e.getFrom().getBlockZ() == e.getTo().getBlockZ()) return;

            Player p = e.getPlayer();
            UUID uuid = p.getUniqueId();

            Boolean prior = inAreaState.get(uuid);
            boolean now = inFlyArea(e.getTo());

            if (prior != null && prior == now) return;

            evaluatePlayer(p, e.getTo(), false);
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onTeleport(PlayerTeleportEvent e) {
            if (e.getTo() == null) return;
            evaluatePlayer(e.getPlayer(), e.getTo(), false);
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onJoin(PlayerJoinEvent e) {
            Player p = e.getPlayer();
            // Run on next tick so Essentials / other join handlers finish restoring legitimate /fly first,
            // preventing AllowFlyForEveryone from mistaking a legitimate /fly player for a non-flyer.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) {
                    evaluatePlayer(p, p.getLocation(), true);
                }
            });
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onQuit(PlayerQuitEvent e) {
            handleDisconnect(e.getPlayer());
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onKick(PlayerKickEvent e) {
            handleDisconnect(e.getPlayer());
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onWorldChange(PlayerChangedWorldEvent e) {
            evaluatePlayer(e.getPlayer(), e.getPlayer().getLocation(), true);
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onRespawn(PlayerRespawnEvent e) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (e.getPlayer().isOnline()) {
                    evaluatePlayer(e.getPlayer(), e.getRespawnLocation(), true);
                }
            });
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onClaimDelete(ClaimDeletedEvent e) {
            // Runs at MONITOR after PlayerListener removes flags from the deleted claim
            for (Player p : Util.getPlayersIn(e.getClaim())) {
                evaluatePlayer(p, p.getLocation(), true);
            }
        }
    }
}