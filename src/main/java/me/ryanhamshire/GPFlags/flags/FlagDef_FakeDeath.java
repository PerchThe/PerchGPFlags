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
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Arrays;
import java.util.List;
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

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Location location = player.getLocation();

        Flag flag = this.getFlagInstanceAtLocation(location, player);
        if (flag == null) return;

        String[] params;
        try {
            params = parseParameters(flag.getParameters());
        } catch (IllegalArgumentException e) {
            // Invalid saved parameters must not cancel the death.
            return;
        }

        Location destination = new Location(
                location.getWorld(),
                Double.parseDouble(params[0]),
                Double.parseDouble(params[1]),
                Double.parseDouble(params[2]),
                location.getYaw(),
                location.getPitch()
        );

        // The first "|" separates the title from the optional subtitle.
        String[] titleParts = params[3].split("\\|", 2);

        Component titleMessage = parseMessage(titleParts[0].trim());

        Component subtitleMessage = titleParts.length > 1
                ? parseMessage(titleParts[1].trim())
                : Component.empty();

        String titleText = LEGACY_OUTPUT.serialize(titleMessage);
        String subtitleText = LEGACY_OUTPUT.serialize(subtitleMessage);

        // Paper restores maximum health by default when death is cancelled.
        event.setCancelled(true);
        event.getDrops().clear();

        // Drop all player items at the original death location.
        dropPlayerItems(player, location);

        // Play the witch laugh at the original death location.
        location.getWorld().playSound(
                location,
                Sound.ENTITY_WITCH_CELEBRATE,
                1.0f,
                1.0f
        );

        // Let Paper finish cancelling the death before teleporting.
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!event.isCancelled() || !player.isOnline() || player.isDead()) {
                return;
            }

            if (player.teleport(destination, TeleportCause.PLUGIN)) {
                player.setFallDistance(0);
                player.setFireTicks(0);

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

    private static void dropPlayerItems(Player player, Location location) {
        World world = location.getWorld();
        if (world == null) {
            return;
        }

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