package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ShadowStyle;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.resource.AddonSet;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * What the active add-ons give the Vibrant Visuals passes, read once each time a set becomes active.
 * Every pass reads the settings of {@link #active()}, so a frame never mixes two sets.
 *
 * While the graphics mode is Vibrant Visuals, Bedrock's own resource pack lies under the add-ons
 * where {@link MojangDownload#VISUALS} holds it, as Bedrock stacks it under every pack: an add-on's entry of
 * the same identifier, or its file at the same path, replaces Mojang's. In Classic the add-ons are
 * read alone, so nothing of Mojang's changes Java's own look.
 */
public record VibrantSettings(ColourGrading.Grades grades, WaterMedia.Waters water, SkyScattering.Atmospheres sky,
    EndFlash.Flashes flashes, ShadowStyle shadows, BiomeFogs fogs) {
    private static volatile List<ConvertedPack> followed = List.of();
    private static volatile VibrantSettings addons = of(List.of(), null);
    private static volatile VibrantSettings layered = addons;

    /**
     * @param mojangs the folder of Bedrock's resource pack to lay under the packs, or null for none
     */
    public static VibrantSettings of(List<ConvertedPack> packs, Path mojangs) {
        ConvertedPack under = mojangs == null ? null : ConvertedPack.mojangs(mojangs, packs);
        List<ConvertedPack> all = under == null ? packs : Stream.concat(Stream.of(under), packs.stream()).toList();
        return new VibrantSettings(ColourGrading.Grades.read(all), WaterMedia.Waters.read(all),
            SkyScattering.Atmospheres.read(all), EndFlash.Flashes.read(all), ShadowStyle.of(all),
            under == null ? BiomeFogs.NONE : BiomeFogs.read(under.pack()));
    }

    public static VibrantSettings active() {
        return GraphicsMode.vibrant() ? layered : addons;
    }

    public static void follow(AddonSet set) {
        followed = set.converted();
        refresh();
    }

    /** Reads the followed set again, with Bedrock's own pack under it where it is held now. */
    public static void refresh() {
        Path mojangs = MojangDownload.VISUALS.held();
        addons = of(followed, null);
        layered = mojangs == null ? addons : of(followed, mojangs);
    }
}
