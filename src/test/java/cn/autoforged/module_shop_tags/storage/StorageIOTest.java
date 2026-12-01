package cn.autoforged.module_shop_tags.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageIOTest {

    @TempDir
    Path dir;

    @Test
    void resolveRejectsPathTraversal() {
        StorageIO io = new StorageIO(this.dir);
        assertThrows(IllegalArgumentException.class, () -> io.resolve("a/b.json"));
        assertThrows(IllegalArgumentException.class, () -> io.resolve("a\\b.json"));
        assertThrows(IllegalArgumentException.class, () -> io.resolve("  "));
        assertEquals(this.dir.toAbsolutePath().normalize().resolve("x.json"), io.resolve("x.json"));
    }

    @Test
    void writeThenReadRoundTripLeavesNoTempFile() throws Exception {
        StorageIO io = new StorageIO(this.dir);
        Path file = io.resolve("x.json");
        io.writeText(file, "hello");
        assertEquals("hello", io.readText(file));
        assertFalse(Files.exists(file.resolveSibling("x.json.tmp")));
    }

    @Test
    void parseFailureCreatesBackupAndBlocksWrites() throws Exception {
        StorageIO io = new StorageIO(this.dir);
        Path file = io.resolve("bad.json");
        Files.createDirectories(this.dir);
        Files.writeString(file, "{not json");
        assertNull(io.read(file, text -> {
            throw new IllegalStateException("坏数据");
        }));
        assertTrue(io.isWriteBlocked(file));
        try (Stream<Path> list = Files.list(this.dir)) {
            assertTrue(list.anyMatch(p -> p.getFileName().toString().startsWith("bad.json.corrupt.")));
        }
        io.writeText(file, "replacement");
        assertEquals("{not json", Files.readString(file));
    }

    @Test
    void missingFileReadsAsNull() {
        StorageIO io = new StorageIO(this.dir);
        assertNull(io.read(io.resolve("none.json"), text -> text));
    }
}
