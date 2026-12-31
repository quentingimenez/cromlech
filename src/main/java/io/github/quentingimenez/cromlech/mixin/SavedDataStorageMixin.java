/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.project.SafeFile;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game writes over the only copy, and we write after each change: a crash meanwhile would lose every project. */
@Mixin(SavedDataStorage.class)
public abstract class SavedDataStorageMixin {
    @WrapOperation(method = "tryWrite", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"))
    private void cromlech$keepTheOldFile(CompoundTag tag, Path file, Operation<Void> write,
            @Local(argsOnly = true) SavedDataType<?> type) throws IOException {
        if (type.id().getNamespace().equals(Cromlech.MOD_ID))
            SafeFile.write(tag, file);
        else
            write.call(tag, file);
    }
}
