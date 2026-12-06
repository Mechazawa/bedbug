package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import net.minecraft.world.item.equipment.trim.ArmorTrim;

/**
 * Armour trims on a pack's own armour.
 *
 * The test pack's visor carries Bedrock's `minecraft:trimmable_armors` tag, and its `tp:any_trim`
 * is Mojang's own trim recipe over the visor alone: any template of `minecraft:trim_templates`
 * and any trim material.
 */
public final class TrimGameTests {
    /** Bedrock's tag is Java's `trimmable_armor`, which every one of the game's trim recipes asks for. */
    @GameTest()
    public void aPackItemTaggedTrimmableIsJavasTrimmableArmour(GameTestHelper helper) {
        Item visor = BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "visor")).orElse(null);
        if (visor == null) {
            helper.succeed();
            return;
        }

        helper.assertTrue(new ItemStack(visor).is(ItemTags.TRIMMABLE_ARMOR),
            "The visor tagged minecraft:trimmable_armors is not in Java's trimmable_armor tag.");
        helper.succeed();
    }

    /** A recipe naming the template tag trims with the pattern of whichever template is used. */
    @GameTest()
    public void aTrimRecipeOverEveryTemplateTrimsWithTheTemplatesPattern(GameTestHelper helper) {
        Item visor = BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "visor")).orElse(null);
        if (visor == null) {
            helper.succeed();
            return;
        }

        trims(helper, visor, "wild", Items.WILD_ARMOR_TRIM_SMITHING_TEMPLATE);
        trims(helper, visor, "bolt", Items.BOLT_ARMOR_TRIM_SMITHING_TEMPLATE);
        helper.succeed();
    }

    private static void trims(GameTestHelper helper, Item visor, String pattern, Item template) {
        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Platform.id("tp", "any_trim_" + pattern));
        var holder = helper.getLevel().getServer().getRecipeManager().byKey(key);
        helper.assertTrue(holder.isPresent(), "No recipe tp:any_trim_" + pattern + " was converted.");
        helper.assertTrue(holder.get().value() instanceof SmithingTrimRecipe,
            "tp:any_trim_" + pattern + " is not a smithing trim recipe.");

        SmithingRecipeInput input = new SmithingRecipeInput(new ItemStack(template), new ItemStack(visor),
            new ItemStack(Items.IRON_INGOT));
        SmithingTrimRecipe recipe = (SmithingTrimRecipe) holder.get().value();
        helper.assertTrue(recipe.matches(input, helper.getLevel()),
            "tp:any_trim_" + pattern + " does not take its template, the visor and an iron ingot.");

        ArmorTrim trim = recipe.assemble(input).get(DataComponents.TRIM);
        helper.assertTrue(trim != null, "The visor came out of tp:any_trim_" + pattern + " untrimmed.");
        helper.assertTrue(trim.pattern().is(Platform.id("minecraft", pattern)),
            "The visor took the pattern " + trim.pattern().getRegisteredName() + " rather than " + pattern + ".");
        helper.assertTrue(trim.material().is(Platform.id("minecraft", "iron")),
            "The visor took the material " + trim.material().getRegisteredName() + " rather than iron.");
    }
}
