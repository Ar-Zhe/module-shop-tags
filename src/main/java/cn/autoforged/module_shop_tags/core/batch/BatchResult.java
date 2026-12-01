package cn.autoforged.module_shop_tags.core.batch;

import java.util.List;

/**
 * 批改结果统计。
 *
 * <p>恒有 {@code success + unchanged + failed == 请求条目数}，且 {@code failures.size() == failed}；
 * 界面据此展示"成功 N、未变化 M、失败 K"。</p>
 *
 * @param success   实际发生变化的条目数
 * @param unchanged 结果与原值相同的条目数
 * @param failed    失败条目数
 * @param failures  逐条失败原因
 */
public record BatchResult(int success, int unchanged, int failed, List<ItemFailure> failures) {

    public BatchResult {
        failures = failures == null ? List.of() : List.copyOf(failures);
        if (success < 0 || unchanged < 0 || failed < 0) {
            throw new IllegalArgumentException("批改统计不能为负");
        }
        if (failures.size() != failed) {
            throw new IllegalArgumentException("失败明细数与失败计数不一致：" + failures.size() + " != " + failed);
        }
    }

    public static BatchResult empty() {
        return new BatchResult(0, 0, 0, List.of());
    }

    /** 请求条目总数。 */
    public int total() {
        return success + unchanged + failed;
    }

    public boolean failedAnything() {
        return failed > 0;
    }
}
