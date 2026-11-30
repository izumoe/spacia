package radio.spacia.radio;

import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class SpeakerGrilleItem extends Item {
    public SpeakerGrilleItem(Properties properties) { super(properties); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        var level = context.getLevel();
        if (player == null || !(level.getBlockEntity(context.getClickedPos()) instanceof RadioBlockEntity radio)) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        radio.claim(player.getUUID());
        if (!radio.canEdit(player.getUUID())) return InteractionResult.FAIL;
        var held = context.getItemInHand();
        var previous = radio.replaceGrille(player.getUUID(), held);
        held.consume(1, player);
        if (held.isEmpty()) return InteractionResult.SUCCESS.heldItemTransformedTo(previous);
        player.getInventory().placeItemBackInInventory(previous, Prediction.SERVER_ONLY);
        return InteractionResult.SUCCESS;
    }
}
