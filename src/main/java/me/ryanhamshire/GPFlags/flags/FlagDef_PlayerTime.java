package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.SetFlagResult;
import me.ryanhamshire.GPFlags.util.Util;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FlagDef_PlayerTime extends PlayerMovementFlagDefinition implements Listener {

    private record SavedTime(boolean custom, long offset, boolean relative) {}

    private final Map<UUID, SavedTime> savedTimes = new ConcurrentHashMap<>();

    public FlagDef_PlayerTime(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public void onChangeClaim(Player player, Location from, Location to, Claim claimFrom, Claim claimTo, @Nullable Flag flagFrom, @Nullable Flag flagTo) {
        // Restore prior /ptime (or reset to world time) when leaving a flagged claim
        if (flagTo == null && flagFrom != null) {
            restorePlayerTime(player);
            return;
        }

        // Set time to new flag if exists
        if (flagTo == null) return;

        // Snapshot player's pre-claim /ptime once before overriding it
        if (flagFrom == null) {
            snapshotIfAbsent(player);
        }
        setPlayerTime(player, flagTo);
    }

    @Override
    public void onFlagSet(Claim claim, String params) {
        for (Player player : Util.getPlayersIn(claim)) {
            Flag effective = getFlagInstanceAtLocation(player.getLocation(), player);
            if (effective != null) {
                snapshotIfAbsent(player);
                setPlayerTime(player, effective);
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
                Flag effective = getFlagInstanceAtLocation(player.getLocation(), player);
                if (effective != null) {
                    setPlayerTime(player, effective);
                } else if (savedTimes.containsKey(player.getUniqueId())) {
                    restorePlayerTime(player);
                }
            }
        });
    }

    private void snapshotIfAbsent(Player player) {
        UUID uuid = player.getUniqueId();
        if (!savedTimes.containsKey(uuid)) {
            boolean custom = !player.isPlayerTimeRelative() || player.getPlayerTimeOffset() != 0L;
            savedTimes.put(uuid, new SavedTime(custom, player.getPlayerTimeOffset(), player.isPlayerTimeRelative()));
        }
    }

    private void restorePlayerTime(Player player) {
        SavedTime saved = savedTimes.remove(player.getUniqueId());
        if (saved != null && saved.custom()) {
            player.setPlayerTime(saved.offset(), saved.relative());
        } else {
            player.resetPlayerTime();
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        savedTimes.remove(event.getPlayer().getUniqueId());
    }

    public void setPlayerTime(Player player, @NotNull Flag flag) {
        String time = flag.parameters;
        if (time.equalsIgnoreCase("day")) {
            player.setPlayerTime(0, false);
        } else if (time.equalsIgnoreCase("noon")) {
            player.setPlayerTime(6000, false);
        } else if (time.equalsIgnoreCase("night")) {
            player.setPlayerTime(12566, false);
        } else if (time.equalsIgnoreCase("midnight")) {
            player.setPlayerTime(18000, false);
        }
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerTimeRequired));
        }
        if (!parameters.equalsIgnoreCase("day") && !parameters.equalsIgnoreCase("noon") &&
                !parameters.equalsIgnoreCase("night") && !parameters.equalsIgnoreCase("midnight")) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerTimeRequired));
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "PlayerTime";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.PlayerTimeSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.PlayerTimeUnSet);
    }

}
