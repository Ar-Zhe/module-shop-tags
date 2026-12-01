package cn.autoforged.module_shop_tags.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.autoforged.module_shop_tags.core.batch.BatchOp;
import cn.autoforged.module_shop_tags.core.batch.BatchRequest;
import cn.autoforged.module_shop_tags.core.batch.BatchResult;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.StorageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Property 5：同一 requestId 重复提交结果不变（幂等）。
 *
 * <p>每个用例使用独立临时目录，验证"重复提交不改变标签、不追加审计、返回同一结果"。</p>
 */
class BatchServicePropertyTest {

    private static final UUID OPERATOR = UUID.fromString("00000000-0000-0000-0000-0000000000bb");

    @Provide
    Arbitrary<Set<TagKey>> tagSets() {
        return Arbitraries.integers().between(0, 6).set().ofMaxSize(3)
                .map(ids -> ids.stream().map(i -> new TagKey("stage", "s" + i))
                        .collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    @Property(tries = 100)
    void property5_repeatedRequestIdIsIdempotent(@ForAll BatchOp op,
                                                 @ForAll("tagSets") Set<TagKey> tags) throws IOException {
        Path dir = Files.createTempDirectory("ms-tags-idem-" + UUID.randomUUID());
        try {
            StorageIO io = new StorageIO(dir);
            BindingRepository repository = new BindingRepository(io);
            repository.load();
            BatchService service = new BatchService(io, repository);
            BatchRequest request = new BatchRequest("req-42", ShopScopeRef.MALL, op, tags,
                    List.of("e-a", "e-b"));
            BatchResult first = service.apply(OPERATOR, request, key -> true);
            Set<TagKey> afterFirst = new LinkedHashSet<>(repository.tagsOf("e-a"));
            BatchResult second = service.apply(OPERATOR, request, key -> true);

            assertEquals(first, second);
            assertEquals(afterFirst, repository.tagsOf("e-a"));
            long lines = Files.isRegularFile(dir.resolve(BatchService.AUDIT_FILE))
                    ? Files.readAllLines(dir.resolve(BatchService.AUDIT_FILE)).size()
                    : 0;
            assertEquals(first.success() > 0 ? 1 : 0, lines);
        } finally {
            deleteRecursively(dir);
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            for (Path path : stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
