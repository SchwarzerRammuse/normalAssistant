package com.normalassistant.indexing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class ChunkPointIdsTest {

    @Test
    void shouldGenerateDeterministicUuidFromChunkId() {
        String first = ChunkPointIds.forChunk(101L);
        String second = ChunkPointIds.forChunk(101L);
        String other = ChunkPointIds.forChunk(102L);

        assertThat(first).isEqualTo(second);
        assertThat(first).isNotEqualTo(other);
        UUID uuid = UUID.fromString(first);
        assertThat(uuid.version()).isEqualTo(3);
        assertThat(uuid.toString()).isEqualTo(first);
    }
}
