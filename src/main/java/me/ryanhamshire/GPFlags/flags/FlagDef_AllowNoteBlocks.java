package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GriefPrevention.ClaimPermission;
import me.ryanhamshire.GriefPrevention.events.ClaimPermissionCheckEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;

public class FlagDef_AllowNoteBlocks extends FlagDefinition {

    public FlagDef_AllowNoteBlocks(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public String getName() {
        return "AllowNoteBlocks";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnabledAllowNoteBlocks);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisabledAllowNoteBlocks);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onClaimPermissionCheck(ClaimPermissionCheckEvent event) {
        if (event.getDenialReason() == null) return;
        if (event.getRequiredPermission() != ClaimPermission.Build) return;

        Event triggering = event.getTriggeringEvent();
        if (!(triggering instanceof PlayerInteractEvent)) return;

        PlayerInteractEvent interactEvent = (PlayerInteractEvent) triggering;
        Action action = interactEvent.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.LEFT_CLICK_BLOCK) return;

        Block block = interactEvent.getClickedBlock();
        if (block == null || block.getType() != Material.NOTE_BLOCK) return;

        Player player = interactEvent.getPlayer();
        // Never bypass sneak-right-click with an item/block in hand (e.g. placing a block/head on the note block).
        if (action == Action.RIGHT_CLICK_BLOCK && player.isSneaking() && isHoldingItem(player, interactEvent.getHand())) {
            return;
        }

        Flag flag = this.getFlagInstanceAtLocation(block.getLocation(), player);
        if (flag == null) return;

        event.setDenialReason(null);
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
}
