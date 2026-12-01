package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * FTB Library 阶段来源（纯反射，无硬依赖）。
 *
 * <p>识别顺序（需求：通用方式优先）：</p>
 * <ol>
 *     <li>玩家实体标签里的 {@code ftb:<阶段>} / {@code stage:<阶段>}，零依赖；</li>
 *     <li>否则若装了 FTB Library，用 {@code StageHelper.INSTANCE.getProvider().has(player, stage)}
 *         逐名查询；候选阶段取"管理员配置的阶段顺序 + 已定义且来源为 stage 的标签"。</li>
 * </ol>
 * <p>{@link #available()} 恒为 true（通用路径总是可用），反射失败只影响兜底路径。</p>
 */
public final class FtbLibraryStageProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "stage";
    private static final String HELPER = "dev.ftb.mods.ftblibrary.integration.stages.StageHelper";
    private static final String PROVIDER = "dev.ftb.mods.ftblibrary.integration.stages.StageProvider";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class.forName(HELPER, false, FtbLibraryStageProvider.class.getClassLoader());
                Class.forName(PROVIDER, false, FtbLibraryStageProvider.class.getClassLoader());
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

    /**
     * 实体标签优先：来源始终"可用"，装了 FTB Library 才走反射兜底。
     *
     * <p>这样只用 {@code /tag <player> add ftb:iron} 的整合包也无需安装 FTB Library。</p>
     */
    @Override
    public boolean available() {
        return true;
    }

    @Override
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
            Class<?> helperClass = Class.forName(HELPER);
            Object helper = helperClass.getField("INSTANCE").get(null);
            Object provider = helperClass.getMethod("getProvider").invoke(helper);
            if (provider == null) {
                return out;
            }
            Method has = Class.forName(PROVIDER).getMethod("has", Player.class, String.class);
            for (String stage : candidates()) {
                Object result = has.invoke(provider, player, stage);
                if (Boolean.TRUE.equals(result)) {
                    out.add(TagKey.of(SOURCE, stage));
                }
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("FTB Library 阶段查询失败：" + throwable, throwable);
        }
        return out;
    }

    /** 候选阶段：显式顺序优先，再并上已定义的 stage 标签，保持顺序去重。 */
    static Set<String> candidates() {
        Set<String> names = new LinkedHashSet<>();
        for (TagKey key : TagStorage.stageOrder().order().ordered()) {
            if (key != null && SOURCE.equals(key.source()) && !key.rawId().isBlank()) {
                names.add(key.rawId());
            }
        }
        TagStorage.repository().tags().forEach(definition -> {
            TagKey key = definition.key();
            if (SOURCE.equals(key.source()) && !key.rawId().isBlank()) {
                names.add(key.rawId());
            }
        });
        return names;
    }
}
