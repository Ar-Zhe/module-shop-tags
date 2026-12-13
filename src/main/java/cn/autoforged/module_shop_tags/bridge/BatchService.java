package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop_tags.core.RequestDedupe;
import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchProcessor;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.BatchResult;
import cn.autoforged.module_shop_tags.core.batch.EntryTagSnapshot;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BatchJournal;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.StorageIO;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 批改事务服务：requestId 去重 → 快照入撤销栈 → 写审计 → 原子写盘 → 异常回滚。
 *
 * <p>同一商店的写操作由单锁串行化；纯 Java，不依赖 Minecraft，可在单元测试里直接跑。</p>
 *
 * <p>审计行写入 {@code config/moduleshop_tags/batch_audit.jsonl}，撤销栈每个商店保留最近
 * {@link #UNDO_DEPTH} 次批改。</p>
 */
public final class BatchService {

    /** 每个商店保留的撤销层数。 */
    public static final int UNDO_DEPTH = 10;
    /** 幂等缓存容量（与 {@link RequestDedupe#CAPACITY} 对齐）。 */
    public static final int RESULT_CACHE = RequestDedupe.CAPACITY;
    /** 批改审计文件名。 */
    public static final String AUDIT_FILE = "batch_audit.jsonl";

    private static final Logger LOGGER = LoggerFactory.getLogger("module_shop_tags/batch");
    private static final Gson GSON = new Gson();
    private static final UUID NO_PLAYER = new UUID(0L, 0L);

    /**
     * 撤销结果。
     *
     * @param ok       是否真的撤销了一层
     * @param restored 恢复的条目数
     * @param reason   {@link #OK} / {@link #EMPTY}
     */
    public record UndoOutcome(boolean ok, int restored, String reason) {
        public static final String OK = "ok";
        public static final String EMPTY = "empty";
    }

    private final StorageIO io;
    private final BindingRepository bindings;
    private final LongSupplier clock;
    private final RequestDedupe dedupe = new RequestDedupe();
    private final BatchJournal journal = new BatchJournal();
    /** 撤销帧：before 是批改前，after 是批改后；撤销时只回退两者之差，不覆盖之后的无关改动。 */
    private record UndoFrame(List<EntryTagSnapshot> before, List<EntryTagSnapshot> after) {
    }

    private final Map<ShopScopeRef, Deque<UndoFrame>> undoStacks = new EnumMap<>(ShopScopeRef.class);
    private final Map<ShopScopeRef, Object> locks = new EnumMap<>(ShopScopeRef.class);
    private final Map<String, CachedResult> results = new LinkedHashMap<>(RESULT_CACHE, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CachedResult> eldest) {
            return size() > RESULT_CACHE;
        }
    };

    /** 首次执行结果 + 内容摘要：摘要不同说明客户端用同一个 requestId 发了不同内容。 */
    private record CachedResult(String digest, BatchResult result) {
    }

    public BatchService(StorageIO io, BindingRepository bindings) {
        this(io, bindings, System::currentTimeMillis);
    }

    public BatchService(StorageIO io, BindingRepository bindings, LongSupplier clock) {
        this.io = Objects.requireNonNull(io, "io");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
        this.clock = clock == null ? System::currentTimeMillis : clock;
        for (ShopScopeRef scope : ShopScopeRef.values()) {
            this.undoStacks.put(scope, new ArrayDeque<>());
            this.locks.put(scope, new Object());
        }
    }

    public BindingRepository bindings() {
        return this.bindings;
    }

    /**
     * 执行一次批改。
     *
     * @param operator  操作者（审计用，可为 {@code null}）
     * @param request   批改请求
     * @param tagUsable 标签可用性（禁用/断源返回 {@code false}）
     * @return 统计结果；同一 requestId 重复提交返回首次结果
     */
    public BatchResult apply(UUID operator, BatchRequest request, Predicate<TagKey> tagUsable) {
        Objects.requireNonNull(request, "request");
        UUID actor = operator == null ? NO_PLAYER : operator;
        Object lock = this.locks.get(request.scope());
        synchronized (lock) {
            String cacheKey = actor + "|" + request.requestId();
            boolean replayable = !request.requestId().isEmpty();
            String digest = request.digest();
            if (replayable) {
                CachedResult cached = this.results.get(cacheKey);
                if (cached != null) {
                    if (!cached.digest().equals(digest)) {
                        // 同 ID 不同内容：不能当成重试，也不能悄悄执行第二次。
                        throw new BatchConflictException("requestId 已被另一份不同内容的批改使用");
                    }
                    return cached.result();
                }
                switch (this.dedupe.claim(actor, request.requestId(), digest, this.clock.getAsLong())) {
                    case DUPLICATE -> {
                        return BatchResult.empty();
                    }
                    case CONFLICT -> throw new BatchConflictException("requestId 已被另一份不同内容的批改使用");
                    case NEW -> {
                        // 继续执行；失败时会 release，保证修复后重试不再被吞。
                    }
                }
            }
            List<EntryTagSnapshot> before = new ArrayList<>(request.entryIds().size());
            for (String entryId : request.entryIds()) {
                before.add(new EntryTagSnapshot(entryId, this.bindings.tagsOf(entryId)));
            }
            UUID tx = UUID.randomUUID();
            String backup = null;
            try {
                BatchResult result = BatchProcessor.apply(request, this.bindings, tagUsable);
                if (result.success() > 0) {
                    List<EntryTagSnapshot> after = new ArrayList<>(before.size());
                    for (EntryTagSnapshot snapshot : before) {
                        after.add(new EntryTagSnapshot(snapshot.entryId(), this.bindings.tagsOf(snapshot.entryId())));
                    }
                    backup = this.journal.prepare(this.io, tx, request.scope(), request.requestId());
                    appendAudit(actor, request.requestId(), "apply", request.scope(), request.op(),
                            before, this.bindings);
                    this.bindings.save();
                    // 唯一的提交点：写盘成功后立即记录，恢复时据此区分「已提交」与「崩溃前准备」。
                    this.journal.mark(this.io, tx, BatchJournal.COMMITTED, request.scope(),
                            request.requestId(), backup);
                    this.journal.forget(this.io, backup);
                    pushUndo(request.scope(), new UndoFrame(List.copyOf(before), List.copyOf(after)));
                }
                if (replayable) {
                    this.results.put(cacheKey, new CachedResult(digest, result));
                }
                return result;
            } catch (IOException | RuntimeException error) {
                this.journal.mark(this.io, tx, BatchJournal.FAILED, request.scope(), request.requestId(), backup);
                rollback(before, backup);
                if (replayable) {
                    // 失败的 requestId 不占用窗口：客户端修好数据后用同一 ID 重试必须能真正执行。
                    this.dedupe.release(actor, request.requestId());
                }
                LOGGER.error("批改失败，已回滚到批改前状态：scope={} op={}", request.scope(), request.op(), error);
                throw new BatchFailedException("批改失败，已回滚", error);
            }
        }
    }

    /** 撤销该商店最近一次批改；栈为空时返回 {@link UndoOutcome#EMPTY}。 */
    public UndoOutcome undoLast(UUID operator, ShopScopeRef scope) {
        Objects.requireNonNull(scope, "scope");
        Object lock = this.locks.get(scope);
        synchronized (lock) {
            Deque<UndoFrame> stack = this.undoStacks.get(scope);
            if (stack.isEmpty()) {
                return new UndoOutcome(false, 0, UndoOutcome.EMPTY);
            }
            UndoFrame frame = stack.pop();
            try {
                int restored = 0;
                for (int i = 0; i < frame.before().size(); i++) {
                    EntryTagSnapshot before = frame.before().get(i);
                    Set<TagKey> after = i < frame.after().size()
                            ? frame.after().get(i).before() : java.util.Set.of();
                    Set<TagKey> current = this.bindings.tagsOf(before.entryId());
                    // 只回退本次批改造成的差异：先去掉当时新增的，再补回当时删除的；
                    // 之后别的批次加的标签保持不动，避免撤销覆盖后续无关修改。
                    java.util.LinkedHashSet<TagKey> reverted = new java.util.LinkedHashSet<>(before.before());
                    for (TagKey tag : current) {
                        if (!after.contains(tag)) {
                            reverted.add(tag);
                        }
                    }
                    this.bindings.setTags(before.entryId(), reverted);
                    restored++;
                }
                appendAudit(operator == null ? NO_PLAYER : operator, "", "undo", scope, null,
                        frame.before(), this.bindings);
                this.bindings.save();
                return new UndoOutcome(true, restored, UndoOutcome.OK);
            } catch (IOException | RuntimeException error) {
                stack.push(frame);
                LOGGER.error("撤销失败，撤销栈保持不变：scope={}", scope, error);
                throw new BatchFailedException("撤销失败", error);
            }
        }
    }

    /** 该商店当前可撤销层数（界面展示"撤销上次批改"是否可用）。 */
    public int undoDepth(ShopScopeRef scope) {
        synchronized (this.locks.get(scope)) {
            return this.undoStacks.get(scope).size();
        }
    }

    private void pushUndo(ShopScopeRef scope, UndoFrame frame) {
        Deque<UndoFrame> stack = this.undoStacks.get(scope);
        stack.push(frame);
        while (stack.size() > UNDO_DEPTH) {
            stack.removeLast();
        }
    }

    /** 失败回滚：把内存恢复到批改前，并尽力把恢复后的状态写回磁盘。 */
    private void rollback(List<EntryTagSnapshot> before, String backupName) {
        for (EntryTagSnapshot snapshot : before) {
            this.bindings.setTags(snapshot.entryId(), snapshot.before());
        }
        try {
            this.bindings.save();
        } catch (IOException error) {
            LOGGER.error("回滚后写盘失败，尝试用事务前像恢复磁盘", error);
            if (backupName != null) {
                try {
                    java.nio.file.Files.copy(this.io.resolve(backupName),
                            this.io.resolve(BindingRepository.FILE_NAME),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    this.bindings.load();
                    LOGGER.warn("已从事务前像恢复 bindings.json：{}", backupName);
                } catch (IOException restoreError) {
                    LOGGER.error("事务前像恢复失败，磁盘内容可能仍是批改后的状态：{}", backupName, restoreError);
                }
            }
        }
    }

    private void appendAudit(UUID operator, String requestId, String type, ShopScopeRef scope, BatchOp op,
                             List<EntryTagSnapshot> before, BindingRepository repository) throws IOException {
        JsonObject line = new JsonObject();
        line.addProperty("time", Instant.ofEpochMilli(this.clock.getAsLong()).toString());
        line.addProperty("operator", operator.toString());
        line.addProperty("type", type);
        if (requestId != null && !requestId.isEmpty()) {
            line.addProperty("requestId", requestId);
        }
        if (op != null) {
            line.addProperty("op", op.key());
        }
        line.addProperty("scope", scope.key());
        JsonArray entries = new JsonArray();
        for (EntryTagSnapshot snapshot : before) {
            JsonObject entry = new JsonObject();
            entry.addProperty("entryId", snapshot.entryId());
            entry.add("before", keyArray(snapshot.before()));
            entry.add("after", keyArray(repository.tagsOf(snapshot.entryId())));
            entries.add(entry);
        }
        line.add("entries", entries);
        this.io.appendLine(AUDIT_FILE, GSON.toJson(line));
    }

    private static JsonArray keyArray(java.util.Set<TagKey> tags) {
        JsonArray array = new JsonArray();
        for (TagKey tag : tags) {
            array.add(tag.id());
        }
        return array;
    }

    /** 同一个 requestId 被用于两份不同内容（客户端复用 ID 的编程错误）。 */
    public static final class BatchConflictException extends RuntimeException {
        public BatchConflictException(String message) {
            super(message);
        }
    }

    /** 批改或撤销失败（已回滚）。 */
    public static final class BatchFailedException extends RuntimeException {
        public BatchFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
