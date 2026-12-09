package at.ioexception.mcaddon.client.integration;

import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;

/** The questions this mod asks Iris. Loaded only while Iris is installed. */
public final class IrisIntegration {
    private IrisIntegration() {
    }

    public static boolean shaderPackInUse() {
        return IrisApi.getInstance().isShaderPackInUse();
    }

    public static boolean packInUse(String name) {
        return shaderPackInUse() && name.equals(Iris.getCurrentPackName());
    }
}
