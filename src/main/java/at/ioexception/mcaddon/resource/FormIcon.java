package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.registry.AddonItems;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The picture an action form button names beside its text: an image an active add-on ships under
 * that path, else the icon of the game's own item or block a Bedrock `textures/items/` or
 * `textures/blocks/` path is named after. Exactly one of the two is set.
 */
public record FormIcon(Identifier texture, Item item) {
    private static final Pattern VANILLA =
        Pattern.compile("textures/(items|blocks)/(?:[\\w/]*/)?(\\w+)(?:\\.(?:png|tga))?");

    /** The picture the path names, or null where neither an active add-on nor the game has one. */
    public static FormIcon tryFrom(String path, AddonSet set) {
        if (path == null || path.isBlank()) return null;
        Identifier texture = set.texture(path);
        if (texture != null) return new FormIcon(texture, null);

        Matcher vanilla = VANILLA.matcher(path);
        if (!vanilla.matches()) return null;
        String name = "minecraft:" + vanilla.group(2);
        Item item = AddonItems.named(name);
        if (item == null || item == Items.AIR) {
            Block block = AddonBlocks.named(name);
            item = block == null ? null : block.asItem();
        }
        return item == null || item == Items.AIR ? null : new FormIcon(null, item);
    }
}
