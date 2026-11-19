package me.ryanhamshire.GPFlags.flags;

import me.ryanhamshire.GPFlags.*;
import me.ryanhamshire.GPFlags.hooks.MythicMobsHook;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTransformEvent;

import java.util.Arrays;
import java.util.List;

public class FlagDef_ProtectNamedMobs extends FlagDefinition {

    public FlagDef_ProtectNamedMobs(FlagManager manager, GPFlags plugin) {
        super(manager, plugin);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        Entity entity = event.getEntity();
        if (!isProtectedNamedMob(entity)) return;

        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEnvironmentalDamage(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent) return;

        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.SUFFOCATION
                && cause != EntityDamageEvent.DamageCause.CRAMMING
                && cause != EntityDamageEvent.DamageCause.DROWNING
                && cause != EntityDamageEvent.DamageCause.FALL) {
            return;
        }

        Entity entity = event.getEntity();
        if (!isProtectedNamedMob(entity)) return;

        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityTransform(EntityTransformEvent event) {
        if (event.getTransformReason() != EntityTransformEvent.TransformReason.LIGHTNING) {
            return;
        }

        Entity entity = event.getEntity();
        if (!isProtectedNamedMob(entity)) return;

        event.setCancelled(true);
    }

    private boolean isProtectedNamedMob(Entity entity) {
        Flag flag = this.getFlagInstanceAtLocation(entity.getLocation(), null);
        if (flag == null) return false;
        if (entity.getCustomName() == null) return false;

        EntityType eType = entity.getType();
        if (eType == EntityType.PLAYER) return false;
        if (eType == EntityType.ARMOR_STAND) return false;
        if (eType == EntityType.ITEM_FRAME) return false;
        if (eType == EntityType.GLOW_ITEM_FRAME) return false;
        if (MythicMobsHook.isMythicMob(entity)) return false;

        return true;
    }

    @Override
    public String getName() {
        return "ProtectNamedMobs";
    }

    @Override
    public MessageSpecifier getSetMessage(String parameters) {
        return new MessageSpecifier(Messages.EnabledProtectNamedMobs);
    }

    @Override
    public MessageSpecifier getUnSetMessage() {
        return new MessageSpecifier(Messages.DisabledProtectNamedMobs);
    }

    @Override
    public List<FlagType> getFlagType() {
        return Arrays.asList(FlagType.CLAIM, FlagType.DEFAULT);
    }

}