package cn.autoforged.module_shop_tags.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 附属配置文件的读写基础设施。
 *
 * <p>写盘一律"临时文件 + 原子替换"；读取或解析失败时把原文件复制为
 * {@code *.corrupt.<yyyyMMdd-HHmmss>.bak} 并阻止后续覆盖写，避免把玩家数据冲掉。</p>
 */
public final class StorageIO {

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/storage");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String TMP_SUFFIX = ".tmp";

    private final Path root;
    private final Set<Path> writeBlocked = ConcurrentHashMap.newKeySet();

    public StorageIO(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /** 解析配置目录下的文件名；拒绝路径穿越。 */
    public Path resolve(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")) {
            throw new IllegalArgumentException("非法文件名：" + fileName);
        }
        return root.resolve(fileName);
    }

    public boolean isWriteBlocked(Path file) {
        return writeBlocked.contains(file.toAbsolutePath().normalize());
    }

    /** 读取文本；文件不存在返回 {@code null}。 */
    public String readText(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * 读取并用给定解析器转换。解析失败时备份原文件、标记禁止覆盖写并返回 {@code null}。
     */
    public <T> T read(Path file, Function<String, T> parser) {
        String text;
        try {
            text = readText(file);
        } catch (IOException exception) {
            LOGGER.error("读取配置失败：{}", file, exception);
            backupCorrupt(file);
            return null;
        }
        if (text == null) {
            return null;
        }
        try {
            return parser.apply(text);
        } catch (RuntimeException exception) {
            LOGGER.error("解析配置失败，原文件已备份：{}", file, exception);
            backupCorrupt(file);
            return null;
        }
    }

    /** 原子写入文本；目标文件处于"禁止覆盖"状态时不做任何事。 */
    public void writeText(Path file, String content) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        if (writeBlocked.contains(target)) {
            LOGGER.warn("配置处于损坏保护状态，跳过写入：{}", target);
            return;
        }
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + TMP_SUFFIX);
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 追加一行文本（批改审计日志用）；目标处于损坏保护状态时跳过。
     *
     * <p>审计日志只追加、不改写，因此不套用原子替换：单行写入由文件系统保证完整。</p>
     */
    public void appendLine(String fileName, String line) throws IOException {
        Path target = resolve(fileName);
        if (this.writeBlocked.contains(target)) {
            LOGGER.warn("配置处于损坏保护状态，跳过审计追加：{}", target);
            return;
        }
        Files.createDirectories(target.getParent());
        Files.writeString(target, (line == null ? "" : line) + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    /** 把损坏文件复制一份备份，并阻止后续覆盖写。 */
    private void backupCorrupt(Path file) {
        Path target = file.toAbsolutePath().normalize();
        writeBlocked.add(target);
        if (!Files.isRegularFile(target)) {
            return;
        }
        String stamp = LocalDateTime.now().format(STAMP);
        Path backup = target.resolveSibling(target.getFileName() + ".corrupt." + stamp + ".bak");
        try {
            Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.error("已备份损坏的配置文件：{}", backup);
        } catch (IOException exception) {
            LOGGER.error("备份损坏的配置文件失败：{}", target, exception);
        }
    }
}
