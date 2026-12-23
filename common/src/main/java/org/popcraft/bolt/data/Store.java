package org.popcraft.bolt.data;

import org.popcraft.bolt.access.AccessList;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.EntityProtection;
import org.popcraft.bolt.protection.PendingTransfer;
import org.popcraft.bolt.util.BlockLocation;
import org.popcraft.bolt.util.Group;

import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface Store {
    CompletableFuture<BlockProtection> loadBlockProtection(BlockLocation location);

    CompletableFuture<Collection<BlockProtection>> loadBlockProtections();

    /**
     * Loads the block protections within a range of chunks. All bounds are inclusive.
     */
    default CompletableFuture<Collection<BlockProtection>> loadBlockProtections(String world, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        return loadBlockProtections().thenApply(protections -> protections.stream()
                .filter(protection -> {
                    final int chunkX = protection.getX() >> 4;
                    final int chunkZ = protection.getZ() >> 4;
                    return chunkX >= minChunkX && chunkX <= maxChunkX && chunkZ >= minChunkZ && chunkZ <= maxChunkZ
                            && world.equals(protection.getWorld());
                })
                .toList());
    }

    void saveBlockProtection(BlockProtection protection);

    default void saveBlockProtections(Collection<BlockProtection> protections) {
        protections.forEach(this::saveBlockProtection);
    }

    void removeBlockProtection(BlockProtection protection);

    CompletableFuture<EntityProtection> loadEntityProtection(UUID id);

    CompletableFuture<Collection<EntityProtection>> loadEntityProtections();

    void saveEntityProtection(EntityProtection protection);

    void removeEntityProtection(EntityProtection protection);

    CompletableFuture<Group> loadGroup(String group);

    CompletableFuture<Collection<Group>> loadGroups();

    void saveGroup(Group group);

    void removeGroup(Group group);

    CompletableFuture<AccessList> loadAccessList(UUID owner);

    CompletableFuture<Collection<AccessList>> loadAccessLists();

    void saveAccessList(AccessList accessList);

    void removeAccessList(AccessList accessList);

    CompletableFuture<Collection<PendingTransfer>> loadPendingTransfers();

    void savePendingTransfer(PendingTransfer transfer);

    void removePendingTransfer(PendingTransfer transfer);

    long pendingSave();

    CompletableFuture<Void> flush();
}
