package radio.spacia.client.audio;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/** Five shape-aware paths, capped to the audible radius; only wool terminates a ray early. */
final class BlockOcclusion {
    static Occlusion sample(BlockGetter world, Vec3 source, Vec3 listener, boolean externalAcoustics) {
        if (source.distanceToSqr(listener) > 48 * 48) return Occlusion.CLEAR;
        Vec3 direction = listener.subtract(source).normalize();
        Vec3 horizontal = new Vec3(-direction.z, 0, direction.x).normalize();
        if (horizontal.lengthSqr() < 0.001) horizontal = new Vec3(1, 0, 0);
        Vec3 vertical = direction.cross(horizontal).normalize();
        int wool = 0, ordinary = 0;
        var trace = new Trace(world, source);
        for (int i = 0; i < 5; i++) {
            Vec3 endpoint = switch (i) {
                case 1 -> listener.add(horizontal.x * 0.25, horizontal.y * 0.25, horizontal.z * 0.25);
                case 2 -> listener.add(-horizontal.x * 0.25, -horizontal.y * 0.25, -horizontal.z * 0.25);
                case 3 -> listener.add(vertical.x * 0.25, vertical.y * 0.25, vertical.z * 0.25);
                case 4 -> listener.add(-vertical.x * 0.25, -vertical.y * 0.25, -vertical.z * 0.25);
                default -> listener;
            };
            trace.listener = endpoint;
            trace.listenerBlock.set(endpoint.x, endpoint.y, endpoint.z);
            trace.obstructed = false;
            boolean sealed = BlockGetter.traverseBlocks(source, endpoint, trace, BlockOcclusion::visit, ignored -> false);
            if (sealed) wool++;
            else if (trace.obstructed) ordinary++;
        }
        return Occlusion.fromPaths(ordinary, wool, 5, externalAcoustics);
    }

    private static final class Trace {
        final BlockGetter world;
        final Vec3 source;
        final BlockPos sourceBlock;
        final BlockPos.MutableBlockPos listenerBlock = new BlockPos.MutableBlockPos();
        Vec3 listener;
        boolean obstructed;

        Trace(BlockGetter world, Vec3 source) {
            this.world = world; this.source = source; sourceBlock = BlockPos.containing(source);
        }
    }

    private static Boolean visit(Trace trace, BlockPos pos) {
        if (pos.equals(trace.sourceBlock) || pos.equals(trace.listenerBlock)) return null;
        var state = trace.world.getBlockState(pos);
        if (!state.isAir() && state.getCollisionShape(trace.world, pos).clip(trace.source, trace.listener, pos) != null) {
            if (state.is(BlockTags.WOOL) || state.is(BlockTags.WOOL_CARPETS)
                    || state.is(BlockTags.WOOL_SLABS) || state.is(BlockTags.WOOL_STAIRS)) return true;
            trace.obstructed = true;
        }
        return null;
    }

    private BlockOcclusion() {}
}
