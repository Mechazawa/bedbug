package at.ioexception.mcaddon.bedrock.model;

import org.joml.Vector3f;

/**
 * A point a bone carries for a pack to hang effects off, as the pack writes it: the offset in the
 * geometry's pixels and, from format 1.16, its own rotation in degrees and whether it takes on the
 * scale of the bones above it.
 */
public record BedrockLocator(Vector3f offset, Vector3f rotation, boolean ignoresInheritedScale) {
}
