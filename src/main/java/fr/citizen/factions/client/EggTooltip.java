package fr.citizen.factions.client;

import fr.citizen.factions.platform.DragonBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;

/** Infobulle des oeufs de dragon : a quelle faction l'oeuf est destine (corrompu = Chasseurs, sinon Dragonniers). */
public final class EggTooltip {
    private EggTooltip() { }

    public static void onTooltip(ItemTooltipEvent e) {
        if (!DragonBridge.isEgg(e.getItemStack())) return;
        boolean corrupted = DragonBridge.isCorruptedEgg(e.getItemStack());
        List<Component> tip = e.getToolTip();
        if (!tip.isEmpty()) {
            MutableComponent name = tip.get(0).copy();
            name.append(Component.literal(corrupted ? "  ☠ Corrompu" : "  ✦ Dragonnier")
                    .withStyle(corrupted ? ChatFormatting.DARK_RED : ChatFormatting.AQUA));
            tip.set(0, name);
        }
        int at = Math.min(1, tip.size());
        if (corrupted) {
            tip.add(at, Component.literal("Réservé aux Chasseurs de dragon").withStyle(ChatFormatting.RED));
            tip.add(at + 1, Component.literal("Les Dragonniers ne peuvent pas le faire éclore.").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        } else {
            tip.add(at, Component.literal("Réservé aux Dragonniers").withStyle(ChatFormatting.AQUA));
            tip.add(at + 1, Component.literal("Les Chasseurs de dragon ne peuvent pas le faire éclore.").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
    }
}
