package cn.autoforged.module_shop_tags.network.chunk;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 大包分片编解码：先 gzip 压缩，再切成固定大小的分片。
 *
 * <p>常量与主模组保持一致（512 KiB 分片、8 MiB 服务端上限），避免两套网络层对不上。</p>
 */
public final class ChunkCodec {

    /** 单片负载上限（压缩后）。 */
    public static final int CHUNK_BYTES = 512 * 1024;
    /** 服务端收到的整体数据上限（解压后）。 */
    public static final int SERVERBOUND_MAX_BYTES = 8 * 1024 * 1024;

    private ChunkCodec() {
    }

    /** gzip 压缩；输入为 null 时返回空数组。 */
    public static byte[] compress(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, raw.length / 4));
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw);
        }
        return out.toByteArray();
    }

    /** 解压；数据超过 {@link #SERVERBOUND_MAX_BYTES} 时抛 {@link IOException}。 */
    public static byte[] decompress(byte[] compressed, int maxBytes) throws IOException {
        if (compressed == null || compressed.length == 0) {
            return new byte[0];
        }
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, compressed.length * 2));
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = gzip.read(buffer)) > 0) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("解压后的数据超过上限：" + total + " > " + maxBytes);
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    public static byte[] decompressServerbound(byte[] compressed) throws IOException {
        return decompress(compressed, SERVERBOUND_MAX_BYTES);
    }

    /** 按 {@link #CHUNK_BYTES} 切片；空数组返回单个空片，保证接收端至少收到一片。 */
    public static List<byte[]> split(byte[] data) {
        List<byte[]> chunks = new ArrayList<>();
        if (data == null || data.length == 0) {
            chunks.add(new byte[0]);
            return chunks;
        }
        int offset = 0;
        while (offset < data.length) {
            int length = Math.min(CHUNK_BYTES, data.length - offset);
            byte[] chunk = new byte[length];
            System.arraycopy(data, offset, chunk, 0, length);
            chunks.add(chunk);
            offset += length;
        }
        return chunks;
    }

    /** 把分片拼回完整数据；下标越界或总数不符时返回 null。 */
    public static byte[] join(byte[][] chunks, int total) {
        if (chunks == null || total <= 0 || total > chunks.length) {
            return null;
        }
        int size = 0;
        for (int i = 0; i < total; i++) {
            if (chunks[i] == null) {
                return null;
            }
            size += chunks[i].length;
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (int i = 0; i < total; i++) {
            System.arraycopy(chunks[i], 0, out, offset, chunks[i].length);
            offset += chunks[i].length;
        }
        return out;
    }

    /**
     * 分片组装器：按 (来源, 会话) 累积分片，集齐后返回整包。
     *
     * <p>服务端每个玩家一个实例，客户端整条连接一个实例；同一玩家并发两次请求时按 sessionId 分开。</p>
     */
    public static final class Assembler {
        private final int maxBytes;
        private byte[][] chunks = new byte[0][];
        private int total = -1;
        private long sessionId = Long.MIN_VALUE;

        /** 客户端/服务端通用：按服务端上限保护。 */
        public Assembler() {
            this(SERVERBOUND_MAX_BYTES);
        }

        public Assembler(int maxBytes) {
            this.maxBytes = maxBytes;
        }

        /**
         * 收下一片。
         *
         * @return 集齐时返回整包（压缩后字节），否则返回 null
         */
        public synchronized byte[] accept(long session, int index, int totalChunks, byte[] data) {
            if (totalChunks <= 0 || totalChunks > 4096 || index < 0 || index >= totalChunks) {
                return null;
            }
            if (session != this.sessionId || totalChunks != this.total) {
                this.sessionId = session;
                this.total = totalChunks;
                this.chunks = new byte[totalChunks][];
            }
            this.chunks[index] = data == null ? new byte[0] : data;
            int assembled = 0;
            for (byte[] chunk : this.chunks) {
                if (chunk == null) {
                    return null;
                }
                assembled += chunk.length;
                if (assembled > this.maxBytes) {
                    clear();
                    return null;
                }
            }
            byte[] joined = join(this.chunks, this.total);
            clear();
            return joined;
        }

        /** 丢弃未完成的分片（断线 / 超时）。 */
        public synchronized void reset() {
            clear();
        }

        private void clear() {
            this.chunks = new byte[0][];
            this.total = -1;
            this.sessionId = Long.MIN_VALUE;
        }
    }
}
