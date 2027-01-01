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
import org.bukkit.WeatherType;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FlagDef_PlayerWeather extends PlayerMovementFlagDefinition implements Listener {

    private final Map<UUID, Optional<WeatherType>> savedWeathers = new ConcurrentHashMap<>();

    public FlagDef_PlayerWeather(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public void onChangeClaim(Player player, Location from, Location to, Claim claimFrom, Claim claimTo, @Nullable Flag flagFrom, @Nullable Flag flagTo) {
        // Restore prior /pweather (or reset to world weather) when leaving a flagged claim
        if (flagTo == null && flagFrom != null) {
            restorePlayerWeather(player);
            return;
        }

        // Set weather to new flag if exists
        if (flagTo == null) return;

        // Snapshot player's pre-claim /pweather once before overriding it
        if (flagFrom == null) {
            snapshotIfAbsent(player);
        }
        setPlayerWeather(player, flagTo);
    }

    @Override
    public void onFlagSet(Claim claim, String params) {
        for (Player player : Util.getPlayersIn(claim)) {
            Flag effective = getFlagInstanceAtLocation(player.getLocation(), player);
            if (effective != null) {
                snapshotIfAbsent(player);
                setPlayerWeather(player, effective);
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
                    setPlayerWeather(player, effective);
                } else if (savedWeathers.containsKey(player.getUniqueId())) {
                    restorePlayerWeather(player);
                }
            }
        });
    }

    private void snapshotIfAbsent(Player player) {
        UUID uuid = player.getUniqueId();
        if (!savedWeathers.containsKey(uuid)) {
            savedWeathers.put(uuid, Optional.ofNullable(player.getPlayerWeather()));
        }
    }

    private void restorePlayerWeather(Player player) {
        Optional<WeatherType> saved = savedWeathers.remove(player.getUniqueId());
        if (saved != null && saved.isPresent()) {
            player.setPlayerWeather(saved.get());
        } else {
            player.resetPlayerWeather();
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        savedWeathers.remove(event.getPlayer().getUniqueId());
    }

    public void setPlayerWeather(Player player, @NotNull Flag flag) {
        String weather = flag.parameters;
        if (weather.equalsIgnoreCase("sun")) {
            player.setPlayerWeather(WeatherType.CLEAR);
        } else if (weather.equalsIgnoreCase("rain")) {
            player.setPlayerWeather(WeatherType.DOWNFALL);
        }
    }

    @Override
    public SetFlagResult validateParameters(String parameters, CommandSender sender) {
        if (parameters.isEmpty()) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerWeatherRequired));
        }
        if (!parameters.equalsIgnoreCase("sun") && !parameters.equalsIgnoreCase("rain")) {
            return new SetFlagResult(false, new MessageSpecifier(Messages.PlayerWeatherRequired));
        }
        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "PlayerWeather";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.PlayerWeatherSet, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.PlayerWeatherUnSet);
    }

}
