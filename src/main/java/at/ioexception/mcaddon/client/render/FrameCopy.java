package at.ioexception.mcaddon.client.render;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * A texture kept the size of the frame, holding a copy of it, which a pass drawing back over the
 * frame reads.
 */
public final class FrameCopy {
    private final String label;
    private GpuTexture copy;
    private GpuTextureView view;

    public FrameCopy(String label) {
        this.label = label;
    }

    /** Copies `colour` aside, making the copy again whenever the frame's size changed. */
    public GpuTextureView of(CommandEncoder encoder, GpuTexture colour) {
        int width = colour.getWidth(0);
        int height = colour.getHeight(0);
        if (copy == null || copy.getWidth(0) != width || copy.getHeight(0) != height) {
            if (copy != null) {
                view.close();
                copy.close();
            }
            GpuDevice device = RenderSystem.getDevice();
            copy = device.createTexture(() -> label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                colour.getFormat(), width, height, 1, 1);
            view = device.createTextureView(copy);
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, width, height);
        return view;
    }
}
