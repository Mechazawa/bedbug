package at.ioexception.mcaddon.bedrock.model;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A locator in Java model space: its offset from its bone's pivot and its own turn, applied after the
 * offset the way a bone's rotation is applied after its pivot.
 */
public record BakedLocator(Vector3f offset, Quaternionf turn, boolean ignoresInheritedScale) {
}
