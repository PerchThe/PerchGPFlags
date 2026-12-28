package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.Flag;
import me.ryanhamshire.GPFlags.FlagManager;
import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.MessageSpecifier;
import me.ryanhamshire.GPFlags.Messages;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Explosive;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;

public class FlagDef_NoVehicleDamage extends FlagDefinition {

    public FlagDef_NoVehicleDamage(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        Vehicle vehicle = event.getVehicle();
        Entity attacker = event.getAttacker();

        // Inspect ONLY the current event's attacker — never stale vehicle.getLastDamageCause().
        boolean isProtectedCause = attacker == null
                || attacker instanceof LightningStrike
                || attacker instanceof Explosive
                || attacker instanceof Creeper
                || attacker instanceof EnderCrystal
                || attacker instanceof Fireball;

        if (!isProtectedCause) return;

        Flag flag = this.getFlagInstanceAtLocation(vehicle.getLocation(), null);
        if (flag == null) return;

        vehicle.setFireTicks(0);
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVehicleEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Vehicle)) return;
        Vehicle vehicle = (Vehicle) event.getEntity();

        EntityDamageEvent.DamageCause cause = event.getCause();
        boolean isProtectedCause = cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || cause == EntityDamageEvent.DamageCause.LIGHTNING
                || cause == EntityDamageEvent.DamageCause.FIRE
                || cause == EntityDamageEvent.DamageCause.FIRE_TICK;

        if (!isProtectedCause) return;

        Flag flag = this.getFlagInstanceAtLocation(vehicle.getLocation(), null);
        if (flag == null) return;

        vehicle.setFireTicks(0);
        event.setCancelled(true);
    }

    @Override
    public String getName() {
        return "NoVehicleDamage";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnabledNoVehicleDamage);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisabledNoVehicleDamage);
    }
}