// What the active add-ons state, written by Bedbug every client tick into one row of texels, each
// holding a float as its four bytes in memory order.
uniform sampler2D vibrantState;

float state(int slot) {
    uvec4 bytes = uvec4(round(texelFetch(vibrantState, ivec2(slot, 0), 0) * 255.0));
    return uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
}

// Slot 0 holds one bit per Bedbug Vibrant Visuals option, in the order VibrantVisuals declares them.
bool partOn(int part) {
    return (int(state(0)) & (1 << part)) != 0;
}
