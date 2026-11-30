package radio.spacia.client.radio;

import java.util.List;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import radio.spacia.radio.RadioBlockEntity;

public final class SpeakerGrilleColors {
    public static final List<BlockTintSource> SOURCES = List.of(new BlockTintSource() {
        @Override public int color(BlockState state) { return 0xff202020; }

        @Override public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
            return level.getBlockEntity(pos) instanceof RadioBlockEntity radio ? 0xff000000 | radio.grilleColor() : color(state);
        }

        @Override public int colorAsTerrainParticle(BlockState state, BlockAndTintGetter level, BlockPos pos) { return -1; }
    });

    private SpeakerGrilleColors() {}
}
