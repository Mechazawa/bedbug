package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ShadowStyle;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.resource.AddonSet;

import java.util.List;

/**
 * What the active add-ons give the Vibrant Visuals passes, read once each time a set becomes active.
 * Every pass reads the settings of {@link #active()}, so a frame never mixes two sets.
 */
public record VibrantSettings(ColourGrading.Grades grades, WaterMedia.Waters water, SkyScattering.Atmospheres sky,
    EndFlash.Flashes flashes, ShadowStyle shadows) {
    private static volatile VibrantSettings active = of(List.of());

    public static VibrantSettings of(List<ConvertedPack> packs) {
        return new VibrantSettings(ColourGrading.Grades.read(packs), WaterMedia.Waters.read(packs),
            SkyScattering.Atmospheres.read(packs), EndFlash.Flashes.read(packs), ShadowStyle.of(packs));
    }

    public static VibrantSettings active() {
        return active;
    }

    public static void follow(AddonSet set) {
        active = of(set.converted());
    }
}
