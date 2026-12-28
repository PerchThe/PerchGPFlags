package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.events.ClaimPermissionCheckEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;

public class FlagDef_PublicContainers extends FlagDefinition {

    public FlagDef_PublicContainers(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    /**
     * Grants ONLY ClaimPermission.Inventory checks triggered by a non-sneaking
     * right-click on an actual container/workstation block inside a claim where
     * PublicContainers is active.
     *
     * Because we hook ClaimPermissionCheckEvent instead of un-cancelling
     * PlayerInteractEvent or PlayerCommandPreprocessEvent:
     * - Build checks (flint & steel, lava, sulfur cube bucket, end crystals, sign editing/dyeing/waxing)
     *   are NEVER bypassed.
     * - Other plugins' LOWEST cancellations (such as /de display editor, PvP combat locks,
     *   command blockers) are NEVER un-cancelled.
     * - Normal subclaims (and crafting/enchanting/smithing tables & ender chests inside subclaims)
     *   work 100% cleanly without ever being force-blocked.
     * - Subclaims do NOT inherit a parent claim's PublicContainers unless explicitly set on the subclaim.
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onClaimPermissionCheck(ClaimPermissionCheckEvent event) {
        // Only intervene when GP would otherwise deny Container/Inventory trust.
        if (event.getDenialReason() == null) return;
        if (event.getRequiredPermission() != ClaimPermission.Inventory) return;

        Event triggering = event.getTriggeringEvent();
        if (!(triggering instanceof PlayerInteractEvent)) return;

        PlayerInteractEvent interactEvent = (PlayerInteractEvent) triggering;
        if (interactEvent.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Block block = interactEvent.getClickedBlock();
        if (block == null) return;

        // Only actual container & workstation blocks — never signs, beehives, composters, berry bushes, etc.
        if (!isPublicContainerBlock(block)) return;

        Player player = interactEvent.getPlayer();

        // Sneaking with an item in hand uses the item (e.g., placing blocks, flint & steel, buckets, end crystals)
        // rather than opening the container — never bypass on sneak-item-use!
        if (player.isSneaking() && isHoldingItem(player, interactEvent.getHand())) {
            return;
        }

        Claim claim = event.getClaim();
        if (claim == null) return;

        Location location = block.getLocation();
        if (!isPublicContainersActive(claim, location, player)) {
            return;
        }

        // Allow GP's container permission check for this container-opening interaction.
        event.setDenialReason(null);
    }

    private boolean isPublicContainersActive(Claim claim, Location location, Player player) {
        String key = this.getName().toLowerCase(Locale.ROOT);
        if (claim.parent != null) {
            // For subclaims, require PublicContainers to be explicitly enabled on the subclaim itself
            // so private/rented subclaims inside a public parent claim stay protected.
            Flag directFlag = GPFlags.getInstance().getFlagManager().getRawClaimFlag(claim, key);
            return directFlag != null && directFlag.getSet();
        }
        Flag flag = this.getFlagInstanceAtLocation(location, player);
        return flag != null;
    }

    private boolean isHoldingItem(Player player, EquipmentSlot hand) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (main != null && main.getType() != Material.AIR) return true;
        if (hand == EquipmentSlot.OFF_HAND) {
            ItemStack off = player.getInventory().getItemInOffHand();
            return off != null && off.getType() != Material.AIR;
        }
        return false;
    }

    private boolean isPublicContainerBlock(Block block) {
        if (block.getState() instanceof Container) {
            return true;
        }

        switch (block.getType()) {
            case CRAFTING_TABLE:
            case ANVIL:
            case CHIPPED_ANVIL:
            case DAMAGED_ANVIL:
            case ENCHANTING_TABLE:
            case LOOM:
            case CARTOGRAPHY_TABLE:
            case SMITHING_TABLE:
            case GRINDSTONE:
            case STONECUTTER:
            case ENDER_CHEST:
            case BEACON:
                return true;
            default:
                return false;
        }
    }

    @Override
    public String getName() {
        return "PublicContainers";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnablePublicContainers);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisablePublicContainers);
    }
}