package fr.citizen.factions.platform;

import fr.citizen.factions.CitizenFactions;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** Objets du mod. La Selle du Chasseur se donne avec /give citizenfactions:selle_chasseur. */
public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CitizenFactions.MOD_ID);

    public static final DeferredItem<Item> HUNTER_SADDLE = ITEMS.register("selle_chasseur",
            () -> new HunterSaddle(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()));

    private ModItems() { }

    public static boolean isHunterSaddle(ItemStack stack) {
        return !stack.isEmpty() && stack.is(HUNTER_SADDLE.get());
    }

    static final class HunterSaddle extends Item {
        HunterSaddle(Properties p) { super(p); }

        @Override
        public boolean isFoil(ItemStack stack) { return true; }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
            lines.add(Component.literal("Réservée aux Chasseurs de dragon.").withStyle(ChatFormatting.DARK_RED));
            lines.add(Component.literal("Clic droit sur un dragon sauvage : il est dompté sur-le-champ.").withStyle(ChatFormatting.GRAY));
            lines.add(Component.literal("La selle est consommée.").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
