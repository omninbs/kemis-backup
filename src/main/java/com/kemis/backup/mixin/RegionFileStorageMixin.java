package com.kemis.backup.mixin;

import com.kemis.backup.core.store.SnapshotFileAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import java.io.IOException;

@Mixin(RegionFileStorage.class)
public abstract class RegionFileStorageMixin {
    @WrapMethod(method = "write(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)V")
    private void kemisBackup$coordinateRegionWrite(ChunkPos chunkPos, CompoundTag data, Operation<Void> original) throws IOException {
        SnapshotFileAccess.lockRegionWrite();
        try {
            original.call(chunkPos, data);
        } finally {
            SnapshotFileAccess.unlockRegionWrite();
        }
    }
}
