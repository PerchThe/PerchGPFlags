package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.SetFlagResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

public class FlagDef_FakeDeath extends FlagDefinition {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private static final LegacyComponentSerializer LEGACY_INPUT =
            LegacyComponentSerializer.legacyAmpersand();

    private static final LegacyComponentSerializer LEGACY_OUTPUT =
            LegacyComponentSerializer.legacySection();

    private static final Pattern LEGACY_CODES =
            Pattern.compile("(?i)&(?:[0-9a-fk-or]|#[0-9a-f]{6})");

    public FlagDef_FakeDeath(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerFatalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        Player player = (Player) event.getEntity();

        // getFinalDamage() already accounts for armor, enchants, resistance, and absorption.
        if (player.getHealth() - event.getFinalDamage() > 0.0) return;
        if (willTotemSave(player, event.getCause())) return;

        Location location = player.getLocation();
        Flag flag = this.getFlagInstanceAtLocation(location, player);
        if (flag == null) return;

        Player killer = resolveKiller(player, event);
        if (killer != null && !killer.equals(player)) {
            player.setKiller(killer);
        }

        if (triggerFakeDeath(player, killer, location, flag, false)) {
            // Cancel before PlayerDeathEvent ever fires so no real death or external death message occurs.
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        // Fallback for deaths that bypass EntityDamageEvent (e.g. /kill or setHealth(0)).
        // Runs at LOW so specialsnowballs (LOWEST) attributes the killer first,
        // and external death-message plugins (NORMAL+) see the cancelled event.
        Player player = event.getEntity();
        Location location = player.getLocation();

        Flag flag = this.getFlagInstanceAtLocation(location, player);
        if (flag == null) return;

        Player killer = player.getKiller();
        if (triggerFakeDeath(player, killer, location, flag, true)) {
            event.setCancelled(true);
            event.deathMessage(null);
            event.setDeathMessage(null);
            event.setDroppedExp(0);
            event.getDrops().clear();
        }
    }

    private static Player resolveKiller(Player victim, EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent) {
            EntityDamageByEntityEvent edbe = (EntityDamageByEntityEvent) event;
            Entity damager = edbe.getDamager();
            Player resolved = extractPlayerKiller(damager, victim);
            if (resolved != null) {
                return resolved;
            }
        }
        Player killer = victim.getKiller();
        return (killer != null && !killer.equals(victim)) ? killer : null;
    }

    private static Player extractPlayerKiller(Entity damager, Player victim) {
        if (damager == null) return null;
        if (damager instanceof Player) {
            Player p = (Player) damager;
            return !p.equals(victim) ? p : null;
        }
        if (damager instanceof Projectile) {
            Projectile proj = (Projectile) damager;
            if (proj.getShooter() instanceof Player) {
                Player p = (Player) proj.getShooter();
                return !p.equals(victim) ? p : null;
            }
        }
        if (damager instanceof TNTPrimed) {
            Entity source = ((TNTPrimed) damager).getSource();
            if (source instanceof Player) {
                Player p = (Player) source;
                return !p.equals(victim) ? p : null;
            }
        }
        if (damager instanceof AreaEffectCloud) {
            AreaEffectCloud cloud = (AreaEffectCloud) damager;
            if (cloud.getSource() instanceof Player) {
                Player p = (Player) cloud.getSource();
                return !p.equals(victim) ? p : null;
            }
        }
        if (damager instanceof Tameable) {
            Tameable tameable = (Tameable) damager;
            if (tameable.getOwner() instanceof Player) {
                Player p = (Player) tameable.getOwner();
                return !p.equals(victim) ? p : null;
            }
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private boolean triggerFakeDeath(
            Player player,
            Player killer,
            Location location,
            Flag flag,
            boolean teleportNextTick
    ) {
        String[] params;
        try {
            params = parseParameters(flag.getParameters());
        } catch (IllegalArgumentException e) {
            // Invalid saved parameters must not cancel the death.
            return false;
        }

        Location destination = new Location(
                location.getWorld(),
                Double.parseDouble(params[0]),
                Double.parseDouble(params[1]),
                Double.parseDouble(params[2]),
                location.getYaw(),
                location.getPitch()
        );

        String killerName = killer != null ? killer.getName() : "Someone";

        // The first "|" separates the title from the optional subtitle.
        String[] titleParts = params[3].split("\\|", 2);

        Component titleMessage = parseMessage(titleParts[0].trim().replace("%killer%", killerName));

        Component subtitleMessage = titleParts.length > 1
                ? parseMessage(titleParts[1].trim().replace("%killer%", killerName))
                : Component.empty();

        String titleText = LEGACY_OUTPUT.serialize(titleMessage);
        String subtitleText = LEGACY_OUTPUT.serialize(subtitleMessage);

        // Always announce one of the Hunger Games elimination messages to all online players + console.
        // Avoids Bukkit.broadcastMessage(), which silently skips players lacking bukkit.broadcast.user.
        String eliminationMessage = pickDeathMessage(player, killer);
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(eliminationMessage);
        }
        Bukkit.getConsoleSender().sendMessage(eliminationMessage);

        // Drop all player items at the original death location.
        dropPlayerItems(player, location);

        // Play the witch laugh at the original death location.
        if (location.getWorld() != null) {
            location.getWorld().playSound(
                    location,
                    Sound.ENTITY_WITCH_CELEBRATE,
                    1.0f,
                    1.0f
            );
        }

        if (!teleportNextTick) {
            player.setHealth(player.getMaxHealth());
            clearPlayerState(player);

            if (player.teleport(destination, TeleportCause.PLUGIN)) {
                player.sendTitle(
                        titleText,
                        subtitleText,
                        6,  // Fade in: 0.3 seconds
                        60, // Stay: 3 seconds
                        10  // Fade out: 0.5 seconds
                );
            }

            // Re-clear next tick in case another listener applied knockback/fire after us.
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (player.isOnline() && !player.isDead()) {
                    clearPlayerState(player);
                }
            });
        } else {
            // Let Paper finish cancelling PlayerDeathEvent before teleporting.
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (!player.isOnline() || player.isDead()) {
                    return;
                }

                if (player.teleport(destination, TeleportCause.PLUGIN)) {
                    clearPlayerState(player);

                    // Send directly through Bukkit, bypassing BukkitAudiences.
                    player.sendTitle(
                            titleText,
                            subtitleText,
                            6,  // Fade in: 0.3 seconds
                            60, // Stay: 3 seconds
                            10  // Fade out: 0.5 seconds
                    );
                }
            });
        }

        return true;
    }

    private static void clearPlayerState(Player player) {
        player.setFallDistance(0);
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.setVelocity(new Vector(0, 0, 0));
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
    }

    private static boolean willTotemSave(Player player, DamageCause cause) {
        String causeName = cause.name();
        if (causeName.equals("VOID") || causeName.equals("KILL") || causeName.equals("WORLD_BORDER")) {
            return false;
        }
        PlayerInventory inv = player.getInventory();
        return inv.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || inv.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private static String pickDeathMessage(Player victim, Player killer) {
        boolean hasKiller = killer != null && !killer.equals(victim);
        String victimName = victim.getName();
        String killerName = hasKiller ? killer.getName() : null;

        switch (ThreadLocalRandom.current().nextInt(3)) {
            case 0:
                return hasKiller
                        ? "\u00A77A cannon echoes in the distance. \u00A7f" + victimName + " \u00A77was taken out by \u00A7f" + killerName + "\u00A77."
                        : "\u00A77A cannon echoes in the distance. \u00A7f" + victimName + " \u00A77is out.";
            case 1:
                return hasKiller
                        ? "\u00A7f" + victimName + " \u00A77fell to \u00A7f" + killerName + " \u00A77in the arena."
                        : "\u00A7f" + victimName + " \u00A77has fallen in the arena.";
            default:
                return hasKiller
                        ? "\u00A7f" + victimName + " \u00A77was eliminated by \u00A7f" + killerName + "\u00A77."
                        : "\u00A7f" + victimName + " \u00A77was eliminated from the games.";
        }
    }

    private static void dropPlayerItems(Player player, Location location) {
        World world = location.getWorld();
        if (world == null) {
            return;
        }
// hi
        PlayerInventory inventory = player.getInventory();
        for (ItemStack item : inventory.getContents()) {
            dropItem(world, location, item);
        }

        dropItem(world, location, player.getItemOnCursor());

        inventory.clear();
        inventory.setArmorContents(null);
        inventory.setItemInOffHand(null);
        player.setItemOnCursor(null);
        player.updateInventory();
    }

    private static void dropItem(World world, Location location, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return;
        }
        if (item.containsEnchantment(Enchantment.VANISHING_CURSE)) {
            return;
        }
        Item dropped = world.dropItemNaturally(location, item.clone());
        dropped.setPickupDelay(40);
    }

    private static String[] parseParameters(String parameters) {
        // X, Y, Z, followed by the entire title/subtitle text.
        String[] params = parameters.trim().split("\\s+", 4);

        if (params.length != 4 || params[3].trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Expected x y z title [| subtitle]"
            );
        }

        for (int i = 0; i < 3; i++) {
            double coordinate = Double.parseDouble(params[i]);

            if (!Double.isFinite(coordinate)) {
                throw new IllegalArgumentException(
                        "Coordinates must be finite"
                );
            }
        }

        String[] titleParts = params[3].split("\\|", 2);
        if (titleParts[0].trim().isEmpty()) {
            throw new IllegalArgumentException("A title is required");
        }

        return params;
    }

    private static Component parseMessage(String message) {
        // GPFlags replaces "&" with section signs when storing parameters.
        String normalized = message.replace('\u00A7', '&');

        if (LEGACY_CODES.matcher(normalized).find()) {
            return LEGACY_INPUT.deserialize(normalized);
        }

        return MINI_MESSAGE.deserialize(normalized);
    }

    @Override
    public SetFlagResult validateParameters(
            String parameters,
            CommandSender sender
    ) {
        try {
            parseParameters(parameters);
        } catch (IllegalArgumentException e) {
            return new SetFlagResult(
                    false,
                    new MessageSpecifier(
                            Messages.FakeDeathCoordinatesRequired
                    )
            );
        }

        return new SetFlagResult(true, this.getSetMessage(parameters));
    }

    @Override
    public String getName() {
        return "FakeDeath";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnableFakeDeath, parameters);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisableFakeDeath);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT);
    }
}