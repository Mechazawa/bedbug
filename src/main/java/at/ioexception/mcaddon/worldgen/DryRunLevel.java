package at.ioexception.mcaddon.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A level a feature can be placed into without changing the world, to learn whether it would
 * succeed there.
 *
 * Every block write lands in an overlay of its own, block reads see the overlay first, and an
 * entity added goes nowhere. Everything else is asked of the real level, so a read that does not
 * go through `getBlockState` or `getFluidState` sees the world as it was.
 */
final class DryRunLevel implements InvocationHandler {
    private final WorldGenLevel real;
    private final Map<BlockPos, BlockState> written = new HashMap<>();

    private DryRunLevel(WorldGenLevel real) {
        this.real = real;
    }

    static WorldGenLevel over(WorldGenLevel real) {
        return (WorldGenLevel) Proxy.newProxyInstance(DryRunLevel.class.getClassLoader(),
            new Class<?>[] {WorldGenLevel.class}, new DryRunLevel(real));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        switch (method.getName()) {
            case "setBlock" -> {
                written.put(((BlockPos) arguments[0]).immutable(), (BlockState) arguments[1]);
                return true;
            }
            case "removeBlock", "destroyBlock" -> {
                written.put(((BlockPos) arguments[0]).immutable(), Blocks.AIR.defaultBlockState());
                return true;
            }
            case "addFreshEntity" -> {
                return true;
            }
            case "getBlockState" -> {
                BlockState overlaid = written.get((BlockPos) arguments[0]);
                if (overlaid != null) return overlaid;
            }
            case "getFluidState" -> {
                BlockState overlaid = written.get((BlockPos) arguments[0]);
                if (overlaid != null) return overlaid.getFluidState();
            }
            case "isStateAtPosition" -> {
                BlockState overlaid = written.get((BlockPos) arguments[0]);
                @SuppressWarnings("unchecked")
                Predicate<BlockState> test = (Predicate<BlockState>) arguments[1];
                if (overlaid != null) return test.test(overlaid);
            }
            case "getBlockEntity" -> {
                if (arguments.length == 1 && written.containsKey((BlockPos) arguments[0])) return null;
            }
            default -> {
            }
        }
        try {
            return method.invoke(real, arguments);
        } catch (InvocationTargetException thrown) {
            throw thrown.getCause();
        }
    }
}
