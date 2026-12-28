package me.ryanhamshire.GPFlags.flags;

import me.perch.elevator.events.ElevatorAttemptEvent;
import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;

import java.util.Arrays;
import java.util.List;

public class FlagDef_NoBlackConcreteElevator extends FlagDefinition {

    public FlagDef_NoBlackConcreteElevator(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @Override
    public String getName() {
        return "NoBlackConcreteElevator";
    }

    @Override
    public MessageSpecifier getSetMessage(String p) {
        return new MessageSpecifier(Messages.EnabledNoBlackConcreteElevator);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisabledNoBlackConcreteElevator);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onElevatorAttempt(ElevatorAttemptEvent event) {
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (loc == null) return;

        Flag flag = this.getFlagInstanceAtLocation(loc, player);
        if (flag == null) return;

        Block feet = loc.getBlock();
        Block below1 = feet.getRelative(BlockFace.DOWN);
        Block below2 = feet.getRelative(BlockFace.DOWN, 2);

        // If the elevator base is a button (e.g. black concrete floor with a button elevator underneath), allow it.
        if (Tag.BUTTONS.isTagged(below1.getType()) || Tag.BUTTONS.isTagged(below2.getType())) {
            return;
        }

        // Block black concrete elevator combinations ('white_concrete, black_concrete' and 'any, black_concrete').
        if (below1.getType() == Material.BLACK_CONCRETE || below2.getType() == Material.BLACK_CONCRETE) {
            event.setCancelled(true);
        }
    }
}
