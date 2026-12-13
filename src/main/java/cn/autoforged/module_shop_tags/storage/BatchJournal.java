package cn.autoforged.module_shop_tags.storage;

import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 批改事务日志：记录「准备 / 提交 / 失败 / 恢复」四个阶段，并提供崩溃恢复。
 *
 * <p>提交顺序（{@link #prepare} → 内存批改 → {@link #commit}）保证任何故障点都能解释：</p>
 * <ol>
 *   <li>准备阶段先复制当前 {@code bindings.json} 为 {@code bindings.json.bak.<tx>}，写日志 PREPARED；</li>
 *   <li>内存批改与原子写盘都成功后才写 COMMITTED，这是唯一的提交点；</li>
 *   <li>异常写 FAILED 并用内存快照回滚；</li>
 *   <li>启动时若发现某 tx 只有 PREPARED 没有 COMMITTED/FAILED（进程在提交前崩溃），
 *       从该 tx 的备份恢复文件并记 RECOVERED——宁可按未提交回滚，也不留下半提交。</li>
 * </ol>
 *
 * <p>日志只追加，损坏行跳过而不阻断启动；恢复失败只记错误并保留备份文件。</p>
 */
public final class BatchJournal {

    public static final String JOURNAL_FILE = "batch_journal.jsonl";
    public static final String PREPARED = "prepared";
    public static final String COMMITTED = "committed";
    public static final String FAILED = "failed";
    public static final String RECOVERED = "recovered";

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/batch");
    private static final Gson GSON = new Gson();

    /** 为一次事务准备前像备份；成功返回备份文件名，无既有文件时返回 {@code null}。 */
    public String prepare(StorageIO io, UUID tx, ShopScopeRef scope, String requestId) throws IOException {
        if (tx == null) {
            return null;
        }
        String backupName = BindingRepository.FILE_NAME + ".bak." + tx;
        boolean copied = io.copyFile(io.resolve(BindingRepository.FILE_NAME), io.resolve(backupName));
        mark(io, tx, PREPARED, scope, requestId, copied ? backupName : null);
        return copied ? backupName : null;
    }

    /** 记录状态；日志追加失败不影响已提交的内存/磁盘结果。 */
    public void mark(StorageIO io, UUID tx, String state, ShopScopeRef scope, String requestId, String backupName) {
        JsonObject line = new JsonObject();
        line.addProperty("time", Instant.now().toString());
        line.addProperty("tx", tx == null ? "" : tx.toString());
        line.addProperty("state", state);
        if (scope != null) {
            line.addProperty("scope", scope.key());
        }
        if (requestId != null && !requestId.isEmpty()) {
            line.addProperty("requestId", requestId);
        }
        if (backupName != null && !backupName.isEmpty()) {
            line.addProperty("backup", backupName);
        }
        try {
            io.appendLine(JOURNAL_FILE, GSON.toJson(line));
        } catch (IOException error) {
            LOGGER.error("写事务日志失败：state={} tx={}", state, tx, error);
        }
    }

    /**
     * 启动恢复：把「已准备但未提交」的事务按回滚处理。
     *
     * @return 实际恢复的事务数
     */
    public int recover(StorageIO io, BindingRepository bindings) {
        Path journal = io.resolve(JOURNAL_FILE);
        if (!Files.isRegularFile(journal)) {
            return 0;
        }
        Map<String, JsonObject> pending = new LinkedHashMap<>();
        try {
            for (String raw : Files.readAllLines(journal)) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                JsonObject line;
                try {
                    line = JsonParser.parseString(raw).getAsJsonObject();
                } catch (RuntimeException malformed) {
                    continue;
                }
                String tx = line.has("tx") ? line.get("tx").getAsString() : "";
                String state = line.has("state") ? line.get("state").getAsString() : "";
                if (tx.isEmpty()) {
                    continue;
                }
                if (PREPARED.equals(state)) {
                    pending.put(tx, line);
                } else {
                    pending.remove(tx);
                }
            }
        } catch (IOException error) {
            LOGGER.error("读取事务日志失败，跳过恢复：{}", journal, error);
            return 0;
        }
        if (pending.isEmpty()) {
            return 0;
        }
        int recovered = 0;
        for (Map.Entry<String, JsonObject> entry : pending.entrySet()) {
            String tx = entry.getKey();
            JsonObject line = entry.getValue();
            String backup = line.has("backup") ? line.get("backup").getAsString() : "";
            if (backup.isEmpty()) {
                // 事务开始前还没有 bindings.json：删除可能写出的半成品即可。
                try {
                    Files.deleteIfExists(io.resolve(BindingRepository.FILE_NAME));
                } catch (IOException error) {
                    LOGGER.error("恢复事务失败：tx={}", tx, error);
                    continue;
                }
            } else {
                try {
                    Files.copy(io.resolve(backup), io.resolve(BindingRepository.FILE_NAME),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException error) {
                    LOGGER.error("恢复事务失败（保留备份文件）：tx={} backup={}", tx, backup, error);
                    continue;
                }
            }
            mark(io, UUID.fromString(tx), RECOVERED,
                    line.has("scope") ? ShopScopeRef.byKey(line.get("scope").getAsString()) : null,
                    line.has("requestId") ? line.get("requestId").getAsString() : null, backup);
            recovered++;
        }
        if (recovered > 0) {
            bindings.load();
            LOGGER.warn("已从备份回滚 {} 个未提交的批改事务", recovered);
        }
        return recovered;
    }

    /** 清理某次事务的备份文件（提交成功后保留最近一份，供人工对照）。 */
    public void forget(StorageIO io, String backupName) {
        if (backupName == null || backupName.isEmpty()) {
            return;
        }
        try {
            Files.deleteIfExists(io.resolve(backupName));
        } catch (IOException error) {
            LOGGER.debug("删除事务备份失败：{}", backupName, error);
        }
    }

    private List<String> readAll(Path journal) throws IOException {
        return new ArrayList<>(Files.readAllLines(journal));
    }
}
