package org.popcraft.bolt.data;

import org.popcraft.bolt.access.AccessList;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.EntityProtection;
import org.popcraft.bolt.protection.PendingTransfer;
import org.popcraft.bolt.util.BlockLocation;
import org.popcraft.bolt.util.ChunkLocation;
import org.popcraft.bolt.util.Group;
import org.popcraft.bolt.util.Metrics;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class SimpleProtectionCache implements Store {
    private final Map<BlockLocation, UUID> cachedBlockLocationId = new ConcurrentHashMap<>();
    private final Map<UUID, BlockLocation> cachedBlockIdLocation = new ConcurrentHashMap<>();
    private final Map<UUID, BlockProtection> cachedBlocks = new ConcurrentHashMap<>();
    private final Map<ChunkLocation, CopyOnWriteArrayList<UUID>> cachedChunkIds = new ConcurrentHashMap<>();
    private final Map<UUID, EntityProtection> cachedEntities = new ConcurrentHashMap<>();
    private final Map<String, Group> cachedGroups = new ConcurrentHashMap<>();
    private final Map<UUID, AccessList> cachedAccessLists = new ConcurrentHashMap<>();
    private final Map<UUID, PendingTransfer> cachedTransfers = new ConcurrentHashMap<>();
    private final Store backingStore;

    public SimpleProtectionCache(final Store backingStore) {
        this.backingStore = backingStore;
        backingStore.loadBlockProtections().join().forEach(blockProtection -> {
            final UUID id = blockProtection.getId();
            final BlockLocation blockLocation = BlockLocation.fromProtection(blockProtection);
            cachedBlockLocationId.put(blockLocation, id);
            cachedBlockIdLocation.put(id, blockLocation);
            cachedBlocks.put(id, blockProtection);
            addToChunk(id, blockLocation);
        });
        backingStore.loadEntityProtections().join().forEach(entityProtection -> cachedEntities.putIfAbsent(entityProtection.getId(), entityProtection));
        backingStore.loadGroups().join().forEach(group -> cachedGroups.putIfAbsent(group.getName(), group));
        backingStore.loadAccessLists().join().forEach(accessList -> cachedAccessLists.putIfAbsent(accessList.getOwner(), accessList));
        backingStore.loadPendingTransfers().join().forEach(transfer -> cachedTransfers.putIfAbsent(transfer.protection(), transfer));
    }

    @Override
    public CompletableFuture<BlockProtection> loadBlockProtection(BlockLocation location) {
        final UUID id = cachedBlockLocationId.get(location);
        final BlockProtection blockProtection = id == null ? null : cachedBlocks.get(id);
        Metrics.recordProtectionAccess(blockProtection != null);
        return CompletableFuture.completedFuture(blockProtection);
    }

    @Override
    public CompletableFuture<Collection<BlockProtection>> loadBlockProtections() {
        return CompletableFuture.completedFuture(cachedBlocks.values());
    }

    @Override
    public CompletableFuture<Collection<BlockProtection>> loadBlockProtections(String world, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        final long chunks = (maxChunkX - (long) minChunkX + 1) * (maxChunkZ - (long) minChunkZ + 1);
        if (chunks > cachedChunkIds.size()) {
            // Most of the range is empty, so going through every protection is faster
            return Store.super.loadBlockProtections(world, minChunkX, minChunkZ, maxChunkX, maxChunkZ);
        }
        final List<BlockProtection> protections = new ArrayList<>();
        for (int x = minChunkX; x <= maxChunkX; ++x) {
            for (int z = minChunkZ; z <= maxChunkZ; ++z) {
                final List<UUID> ids = cachedChunkIds.get(new ChunkLocation(world, x, z));
                if (ids == null) {
                    continue;
                }
                for (final UUID id : ids) {
                    final BlockProtection protection = cachedBlocks.get(id);
                    if (protection != null) {
                        protections.add(protection);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(protections);
    }

    @Override
    public void saveBlockProtection(BlockProtection protection) {
        final UUID id = protection.getId();
        final BlockLocation oldBlockLocation = cachedBlockIdLocation.remove(id);
        if (oldBlockLocation != null) {
            cachedBlockLocationId.remove(oldBlockLocation, id);
        }
        final BlockLocation blockLocation = BlockLocation.fromProtection(protection);
        cachedBlockLocationId.put(blockLocation, id);
        cachedBlockIdLocation.put(id, blockLocation);
        cachedBlocks.put(id, protection);
        if (oldBlockLocation == null) {
            addToChunk(id, blockLocation);
        } else if (!ChunkLocation.fromBlock(oldBlockLocation).equals(ChunkLocation.fromBlock(blockLocation))) {
            removeFromChunk(id, oldBlockLocation);
            addToChunk(id, blockLocation);
        }
        backingStore.saveBlockProtection(protection);
    }

    @Override
    public void saveBlockProtections(Collection<BlockProtection> protections) {
        for (final BlockProtection protection : protections) {
            final BlockLocation oldBlockLocation = cachedBlockIdLocation.remove(protection.getId());
            if (oldBlockLocation != null) {
                cachedBlockLocationId.remove(oldBlockLocation, protection.getId());
                removeFromChunk(protection.getId(), oldBlockLocation);
            }
        }
        for (final BlockProtection protection : protections) {
            final UUID id = protection.getId();
            final BlockLocation blockLocation = BlockLocation.fromProtection(protection);
            cachedBlockLocationId.put(blockLocation, id);
            cachedBlockIdLocation.put(id, blockLocation);
            cachedBlocks.put(id, protection);
            addToChunk(id, blockLocation);
        }
        backingStore.saveBlockProtections(protections);
    }

    @Override
    public void removeBlockProtection(BlockProtection protection) {
        final UUID id = protection.getId();
        final BlockLocation blockLocation = cachedBlockIdLocation.remove(id);
        cachedBlocks.remove(id);
        if (blockLocation != null) {
            cachedBlockLocationId.remove(blockLocation, id);
            removeFromChunk(id, blockLocation);
        }
        backingStore.removeBlockProtection(protection);
    }

    private void addToChunk(UUID id, BlockLocation blockLocation) {
        cachedChunkIds.compute(ChunkLocation.fromBlock(blockLocation), (chunk, ids) -> {
            final CopyOnWriteArrayList<UUID> chunkIds = ids == null ? new CopyOnWriteArrayList<>() : ids;
            chunkIds.addIfAbsent(id);
            return chunkIds;
        });
    }

    private void removeFromChunk(UUID id, BlockLocation blockLocation) {
        cachedChunkIds.computeIfPresent(ChunkLocation.fromBlock(blockLocation), (chunk, ids) -> {
            ids.remove(id);
            return ids.isEmpty() ? null : ids;
        });
    }

    @Override
    public CompletableFuture<EntityProtection> loadEntityProtection(UUID id) {
        final EntityProtection entityProtection = cachedEntities.get(id);
        Metrics.recordProtectionAccess(entityProtection != null);
        return CompletableFuture.completedFuture(entityProtection);
    }

    @Override
    public CompletableFuture<Collection<EntityProtection>> loadEntityProtections() {
        return CompletableFuture.completedFuture(cachedEntities.values());
    }

    @Override
    public void saveEntityProtection(EntityProtection protection) {
        cachedEntities.put(protection.getId(), protection);
        backingStore.saveEntityProtection(protection);
    }

    @Override
    public void removeEntityProtection(EntityProtection protection) {
        cachedEntities.remove(protection.getId());
        backingStore.removeEntityProtection(protection);
    }

    @Override
    public CompletableFuture<Group> loadGroup(String group) {
        return CompletableFuture.completedFuture(cachedGroups.get(group));
    }

    @Override
    public CompletableFuture<Collection<Group>> loadGroups() {
        return CompletableFuture.completedFuture(cachedGroups.values());
    }

    @Override
    public void saveGroup(Group group) {
        cachedGroups.put(group.getName(), group);
        backingStore.saveGroup(group);
    }

    @Override
    public void removeGroup(Group group) {
        cachedGroups.remove(group.getName());
        backingStore.removeGroup(group);
    }

    @Override
    public CompletableFuture<AccessList> loadAccessList(UUID owner) {
        return CompletableFuture.completedFuture(cachedAccessLists.get(owner));
    }

    @Override
    public CompletableFuture<Collection<AccessList>> loadAccessLists() {
        return CompletableFuture.completedFuture(cachedAccessLists.values());
    }

    @Override
    public void saveAccessList(AccessList accessList) {
        cachedAccessLists.put(accessList.getOwner(), accessList);
        backingStore.saveAccessList(accessList);
    }

    @Override
    public void removeAccessList(AccessList accessList) {
        cachedAccessLists.remove(accessList.getOwner());
        backingStore.removeAccessList(accessList);
    }

    @Override
    public CompletableFuture<Collection<PendingTransfer>> loadPendingTransfers() {
        return CompletableFuture.completedFuture(cachedTransfers.values());
    }

    @Override
    public void savePendingTransfer(PendingTransfer transfer) {
        cachedTransfers.put(transfer.protection(), transfer);
        backingStore.savePendingTransfer(transfer);
    }

    @Override
    public void removePendingTransfer(PendingTransfer transfer) {
        cachedTransfers.remove(transfer.protection());
        backingStore.removePendingTransfer(transfer);
    }

    @Override
    public long pendingSave() {
        return backingStore.pendingSave();
    }

    @Override
    public CompletableFuture<Void> flush() {
        return backingStore.flush();
    }
}
