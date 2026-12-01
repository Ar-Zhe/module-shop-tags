package cn.autoforged.module_shop_tags.bridge;

import cn.autoforged.module_shop_tags.core.RequestDedupe;
import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchProcessor;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.BatchResult;
import cn.autoforged.module_shop_tags.core.batch.EntryTagSnapshot;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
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
    private final Map<ShopScopeRef, Deque<List<EntryTagSnapshot>>> undoStacks = new EnumMap<>(ShopScopeRef.class);
    private final Map<ShopScopeRef, Object> locks = new EnumMap<>(ShopScopeRef.class);
    private final Map<String, BatchResult> results = new LinkedHashMap<>(RESULT_CACHE, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BatchResult> eldest) {
            return size() > RESULT_CACHE;
        }
    };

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
            if (replayable) {
                BatchResult cached = this.results.get(cacheKey);
                if (cached != null) {
                    return cached;
                }
                if (this.dedupe.duplicate(actor, request.requestId(), this.clock.getAsLong())) {
                    return BatchResult.empty();
                }
            }
            List<EntryTagSnapshot> before = new ArrayList<>(request.entryIds().size());
            for (String entryId : request.entryIds()) {
                before.add(new EntryTagSnapshot(entryId, this.bindings.tagsOf(entryId)));
            }
            try {
                BatchResult result = BatchProcessor.apply(request, this.bindings, tagUsable);
                if (result.success() > 0) {
                    appendAudit(actor, request.requestId(), "apply", request.scope(), request.op(),
                            before, this.bindings);
                    this.bindings.save();
                    pushUndo(request.scope(), before);
                }
                if (replayable) {
                    this.results.put(cacheKey, result);
                }
                return result;
            } catch (IOException | RuntimeException error) {
                rollback(before);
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
            Deque<List<EntryTagSnapshot>> stack = this.undoStacks.get(scope);
            if (stack.isEmpty()) {
                return new UndoOutcome(false, 0, UndoOutcome.EMPTY);
            }
            List<EntryTagSnapshot> snapshots = stack.pop();
            try {
                for (EntryTagSnapshot snapshot : snapshots) {
                    this.bindings.setTags(snapshot.entryId(), snapshot.before());
                }
                appendAudit(operator == null ? NO_PLAYER : operator, "", "undo", scope, null,
                        snapshots, this.bindings);
                this.bindings.save();
                return new UndoOutcome(true, snapshots.size(), UndoOutcome.OK);
            } catch (IOException | RuntimeException error) {
                stack.push(snapshots);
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

    private void pushUndo(ShopScopeRef scope, List<EntryTagSnapshot> snapshots) {
        Deque<List<EntryTagSnapshot>> stack = this.undoStacks.get(scope);
        stack.push(List.copyOf(snapshots));
        while (stack.size() > UNDO_DEPTH) {
            stack.removeLast();
        }
    }

    /** 失败回滚：把内存恢复到批改前，并尽力把恢复后的状态写回磁盘。 */
    private void rollback(List<EntryTagSnapshot> before) {
        for (EntryTagSnapshot snapshot : before) {
            this.bindings.setTags(snapshot.entryId(), snapshot.before());
        }
        try {
            this.bindings.save();
        } catch (IOException error) {
            LOGGER.error("回滚后写盘失败，磁盘内容可能仍是批改后的状态", error);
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

    /** 批改或撤销失败（已回滚）。 */
    public static final class BatchFailedException extends RuntimeException {
        public BatchFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
