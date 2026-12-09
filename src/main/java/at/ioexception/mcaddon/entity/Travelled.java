package at.ioexception.mcaddon.entity;

import net.minecraft.world.phys.Vec3;

/**
 * How far an entity has gone across the ground since it was loaded, counted from the steps it took
 * between ticks however it took them, in the unit of Java's `moveDist`. Every entity answers it.
 */
public interface Travelled {
    float mcaddon$travelled();

    /**
     * The way and how far, in blocks, the entity went between the last two times the level had it
     * remember where it stood. Inside a tick that is the step of the tick before.
     */
    Vec3 mcaddon$lastStep();
}
