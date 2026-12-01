package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * KubeJS 阶段来源（纯反射，无硬依赖）。
 *
 * <p>识别顺序（需求：通用方式优先）：</p>
 * <ol>
 *     <li>玩家实体标签里的 {@code kubejs:<阶段>}，零依赖；</li>
 *     <li>否则若装了 KubeJS，用 {@code StageEvents.get(player).getAll()} 全量枚举。</li>
 * </ol>
 * <p>来源 ID 用 {@code kubejs_stage} 以区别于 FTB Library 的 {@code stage}，两者都进入阶段维度
 * （见 {@code StageResolver}）。</p>
 */
public final class KubeJsStageProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "kubejs_stage";
    private static final String STAGE_EVENTS = "dev.latvian.mods.kubejs.stages.StageEvents";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class.forName(STAGE_EVENTS, false, KubeJsStageProvider.class.getClassLoader());
                cached = Boolean.TRUE;
            } catch (Throwable throwable) {
                cached = Boolean.FALSE;
            }
            present = cached;
        }
        return cached;
    }

    @Override
    public String sourceId() {
        return SOURCE;
    }

    /** 实体标签优先：来源始终"可用"，装了 KubeJS 才走反射兜底。 */
    @Override
    public boolean available() {
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null) {
            return Set.of();
        }
        Set<TagKey> out = new LinkedHashSet<>();
        for (String stage : TagNamespaces.idsForSource(player.getTags(), SOURCE)) {
            out.add(TagKey.of(SOURCE, stage));
        }
        if (!out.isEmpty() || !present()) {
            return out;
        }
        try {
            Class<?> events = Class.forName(STAGE_EVENTS);
            Object stages = events.getMethod("get", Player.class).invoke(null, player);
            if (stages == null) {
                return out;
            }
            Object all = stages.getClass().getMethod("getAll").invoke(stages);
            if (all instanceof Collection<?> collection) {
                for (Object value : collection) {
                    if (value instanceof String stage && !stage.isBlank()) {
                        out.add(TagKey.of(SOURCE, stage));
                    }
                }
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("KubeJS 阶段查询失败：" + throwable, throwable);
        }
        return out;
    }
}
