package cn.autoforged.module_shop_tags.compat;

import cn.autoforged.module_shop_tags.core.model.TagKey;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * FTB Quests 来源（纯反射，无硬依赖）：任务开始/完成/奖励领取建成不同原始 ID。
 *
 * <p>原始 ID 形态：{@code started:<code>}、{@code done:<code>}、{@code reward:<code>}
 * （该任务已领取过奖励时出现）。未安装 FTB Quests 时不可用——本地服务端未装，
 * 因此它不会影响其它来源（需求 7.7/9.7）。</p>
 */
public final class FtbQuestsProvider implements TagProvider {

    /** 来源 ID。 */
    public static final String SOURCE = "quest";
    private static final String API = "dev.ftb.mods.ftbquests.api.FTBQuestsAPI";
    private static final String TEAM_DATA = "dev.ftb.mods.ftbquests.quest.TeamData";
    private static final String QUEST_OBJECT = "dev.ftb.mods.ftbquests.quest.QuestObject";
    private static volatile Boolean present;

    private static boolean present() {
        Boolean cached = present;
        if (cached == null) {
            try {
                Class.forName(API, false, FtbQuestsProvider.class.getClassLoader());
                Class.forName(TEAM_DATA, false, FtbQuestsProvider.class.getClassLoader());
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

    @Override
    public boolean available() {
        return present();
    }

    /**
     * 所有已定义任务的完成标签及标题（不依赖玩家进度），供阶段图选择器直接挑选。
     * 未安装 FTB Quests 或读取失败时返回空表，不影响其它来源。
     */
    public static Map<TagKey, String> knownQuestTitles() {
        Map<TagKey, String> out = new LinkedHashMap<>();
        if (!present()) {
            return out;
        }
        try {
            Class<?> apiClass = Class.forName(API);
            Object api = apiClass.getMethod("api").invoke(null);
            Object file = api.getClass().getMethod("getQuestFile", boolean.class).invoke(api, false);
            if (file == null) {
                return out;
            }
            List<?> chapters = (List<?>) file.getClass().getMethod("getAllChapters").invoke(file);
            for (Object chapter : chapters) {
                List<?> quests = (List<?>) chapter.getClass().getMethod("getQuests").invoke(chapter);
                for (Object quest : quests) {
                    String code = (String) quest.getClass().getMethod("getCodeString").invoke(quest);
                    if (code == null || code.isBlank()) {
                        continue;
                    }
                    String title = "";
                    try {
                        Object value = quest.getClass().getMethod("getTitle").invoke(quest);
                        if (value instanceof Component component) {
                            title = component.getString();
                        }
                    } catch (Throwable ignored) {
                        title = "";
                    }
                    out.put(TagKey.of(SOURCE, "done:" + code), title.isBlank() ? code : title);
                }
            }
        } catch (Throwable throwable) {
            // 任务标题只是选择器的便利信息；读取失败时保持空表，不阻断阶段图。
        }
        return out;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Collection<TagKey> enumerate(ServerPlayer player) {
        if (player == null || !present()) {
            return Set.of();
        }
        Set<TagKey> out = new LinkedHashSet<>();
        try {
            Class<?> apiClass = Class.forName(API);
            Object api = apiClass.getMethod("api").invoke(null);
            Object file = api.getClass().getMethod("getQuestFile", boolean.class).invoke(api, false);
            if (file == null) {
                return out;
            }
            Optional<?> team = (Optional<?>) file.getClass().getMethod("getTeamData", net.minecraft.world.entity.player.Player.class)
                    .invoke(file, player);
            if (team.isEmpty()) {
                return out;
            }
            Object data = team.get();
            Class<?> teamClass = Class.forName(TEAM_DATA);
            Class<?> objectClass = Class.forName(QUEST_OBJECT);
            Method isStarted = teamClass.getMethod("isStarted", objectClass);
            Method isCompleted = teamClass.getMethod("isCompleted", objectClass);
            Method claimed = teamClass.getMethod("isRewardClaimed", java.util.UUID.class,
                    Class.forName("dev.ftb.mods.ftbquests.quest.reward.Reward"));
            List<?> chapters = (List<?>) file.getClass().getMethod("getAllChapters").invoke(file);
            for (Object chapter : chapters) {
                List<?> quests = (List<?>) chapter.getClass().getMethod("getQuests").invoke(chapter);
                for (Object quest : quests) {
                    String code = (String) quest.getClass().getMethod("getCodeString").invoke(quest);
                    if (code == null || code.isBlank()) {
                        continue;
                    }
                    if (Boolean.TRUE.equals(isCompleted.invoke(data, quest))) {
                        out.add(TagKey.of(SOURCE, "done:" + code));
                    } else if (Boolean.TRUE.equals(isStarted.invoke(data, quest))) {
                        out.add(TagKey.of(SOURCE, "started:" + code));
                    }
                    if (Boolean.TRUE.equals(isCompleted.invoke(data, quest))) {
                        Object rewards = quest.getClass().getMethod("getRewards").invoke(quest);
                        if (rewards instanceof Collection<?> collection) {
                            for (Object reward : collection) {
                                if (Boolean.TRUE.equals(claimed.invoke(data, player.getUUID(), reward))) {
                                    out.add(TagKey.of(SOURCE, "reward:" + code));
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable throwable) {
            throw new IllegalStateException("FTB Quests 数据读取失败：" + throwable, throwable);
        }
        return out;
    }
}
