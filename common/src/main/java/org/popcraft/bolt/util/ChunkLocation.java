package org.popcraft.bolt.util;

public record ChunkLocation(String world, int x, int z) {
    public static ChunkLocation fromBlock(final BlockLocation blockLocation) {
        return new ChunkLocation(blockLocation.world(), blockLocation.x() >> 4, blockLocation.z() >> 4);
    }
}
