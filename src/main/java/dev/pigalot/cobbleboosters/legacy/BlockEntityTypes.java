package dev.pigalot.cobbleboosters.legacy;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * Java because Kotlin can't pass the null data fixer type that mod block entities use (vanilla's annotations say the
 * parameter is never null, and warnings are errors in this build).
 */
public final class BlockEntityTypes {
    private BlockEntityTypes() {
    }

    public static <T extends BlockEntity> BlockEntityType<T> build(BlockEntityType.Builder<T> builder) {
        return builder.build(null);
    }
}
