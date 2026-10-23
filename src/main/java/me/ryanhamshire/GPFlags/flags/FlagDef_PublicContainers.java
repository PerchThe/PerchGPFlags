package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;

public class FlagDef_PublicContainers extends FlagDefinition {

    public FlagDef_PublicContainers(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    // --- COMMAND ALLOWANCE LOGIC ---
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!event.isCancelled()) return;

        Player player = event.getPlayer();
        Location location = player.getLocation();

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, null);
        if (claim == null) return;

        Flag flag = this.getFlagInstanceAtLocation(location, player);
        if (flag == null) return;

        if (claim.allowAccess(player) == null) {
            return;
        }

        event.setCancelled(false);
    }

    // --- CONTAINER / SIGN LOGIC ---
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Block block = event.getClickedBlock();
        if (block == null) return;

        boolean isContainer = isContainerOrWorkbench(block);
        boolean isSign = block.getState() instanceof Sign;

        if (!isContainer && !isSign) return;

        Player player = event.getPlayer();
        Location location = block.getLocation();

        Claim claim = GriefPrevention.instance.dataStore.getClaimAt(location, false, null);

        if (claim == null) return;

        // If it's a container in a subclaim, we FORCE BLOCK it if they aren't explicitly trusted.
        if (isContainer && claim.parent != null) {
            if (!hasExplicitRights(claim, player)) {
                event.setCancelled(true);
            }
            return;
        }

        // Top level claim logic
        Flag flag = this.getFlagInstanceAtLocation(location, player);
        if (flag == null) return;

        if (player.isSneaking() && event.getItem() != null && event.getItem().getType().isBlock()) {
            return;
        }

        event.setCancelled(false);
        event.setUseInteractedBlock(Event.Result.ALLOW);
    }

    /**
     * Verifies if a player is explicitly trusted in a claim or its parent.
     */
    private boolean hasExplicitRights(Claim claim, Player player) {
        // GriefPrevention's allowContainers method returns null if the player IS allowed,
        // and returns a String (the error message) if they are DENIED.
        // This safely checks Owner, Admin bypass, and Trust all at once!
        return claim.allowContainers(player) == null;
    }

    private boolean isContainerOrWorkbench(Block block) {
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