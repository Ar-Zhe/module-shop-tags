package cn.autoforged.module_shop_tags.network.chunk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ChunkCodecTest {

    @Test
    void compressAndDecompressRoundTrip() throws IOException {
        byte[] raw = new byte[9000];
        new Random(42L).nextBytes(raw);
        assertArrayEquals(raw, ChunkCodec.decompress(ChunkCodec.compress(raw), ChunkCodec.SERVERBOUND_MAX_BYTES));
        assertArrayEquals(new byte[0], ChunkCodec.compress(new byte[0]));
        assertArrayEquals(new byte[0], ChunkCodec.decompress(new byte[0], 16));
    }

    @Test
    void decompressRejectsOversizedPayload() throws IOException {
        byte[] raw = new byte[4096];
        byte[] compressed = ChunkCodec.compress(raw);
        assertThrowsIo(compressed);
    }

    private static void assertThrowsIo(byte[] compressed) {
        try {
            ChunkCodec.decompress(compressed, 16);
            org.junit.jupiter.api.Assertions.fail("应当因超过上限抛 IOException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    @Test
    void splitProducesExpectedChunkCount() {
        assertEquals(1, ChunkCodec.split(new byte[0]).size());
        assertEquals(1, ChunkCodec.split(new byte[1]).size());
        assertEquals(1, ChunkCodec.split(new byte[ChunkCodec.CHUNK_BYTES]).size());
        assertEquals(2, ChunkCodec.split(new byte[ChunkCodec.CHUNK_BYTES + 1]).size());
    }

    @Test
    void joinRestoresOriginalBytes() {
        byte[] raw = new byte[ChunkCodec.CHUNK_BYTES * 2 + 7];
        new Random(7L).nextBytes(raw);
        List<byte[]> chunks = ChunkCodec.split(raw);
        assertArrayEquals(raw, ChunkCodec.join(chunks.toArray(new byte[0][]), chunks.size()));
        assertNull(ChunkCodec.join(new byte[][]{null}, 1));
        assertNull(ChunkCodec.join(new byte[0][], 1));
    }

    @Test
    void assemblerCollectsOutOfOrderChunks() {
        ChunkCodec.Assembler assembler = new ChunkCodec.Assembler(1024);
        assertNull(assembler.accept(9L, 1, 3, new byte[]{2}));
        assertNull(assembler.accept(9L, 0, 3, new byte[]{1}));
        byte[] joined = assembler.accept(9L, 2, 3, new byte[]{3});
        assertNotNull(joined);
        assertArrayEquals(new byte[]{1, 2, 3}, joined);
    }

    @Test
    void assemblerResetsOnSessionChangeAndOversize() {
        ChunkCodec.Assembler assembler = new ChunkCodec.Assembler(2);
        assertNull(assembler.accept(1L, 0, 2, new byte[]{1}));
        // 换会话：旧分片丢弃，新会话从头开始
        assertNull(assembler.accept(2L, 0, 2, new byte[]{1}));
        assertNull(assembler.accept(2L, 1, 2, new byte[]{2, 3}));
        assertNull(assembler.accept(3L, 0, 1, new byte[]{1, 2, 3}));
        assembler.reset();
        assertNull(assembler.accept(5L, 1, 1, new byte[]{1}));
    }
}
