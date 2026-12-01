package cn.autoforged.module_shop_tags.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** 维度配置与玩家查询结果的客户端快照（服务端是唯一事实来源）。 */
public final class ClientDimensionState {

    private static volatile List<String> order = List.of();
    private static volatile Map<String, String> professions = Map.of();
    private static volatile List<String> playerTags = List.of();
    private static volatile String playerName = "";
    private static volatile String error = "";
    private static volatile String accessPlayer = "";
    private static volatile String accessEntry = "";
    private static volatile String accessState = "";
    private static volatile String accessReason = "";
    private static volatile String accessStrategy = "";
    private static volatile boolean accessBound;
    private static volatile List<String> accessHit = List.of();
    private static volatile List<String> accessMissing = List.of();
    private static volatile long revision;

    private ClientDimensionState() {
    }

    public static void apply(CompoundTag tag) {
        switch (tag.getString("kind")) {
            case "dimension_config" -> {
                List<String> nextOrder = new ArrayList<>();
                ListTag orderTag = tag.getList("order", net.minecraft.nbt.Tag.TAG_STRING);
                for (int i = 0; i < orderTag.size(); i++) {
                    nextOrder.add(orderTag.getString(i));
                }
                Map<String, String> nextProfessions = new LinkedHashMap<>();
                CompoundTag professionsTag = tag.getCompound("professions");
                for (String key : professionsTag.getAllKeys()) {
                    nextProfessions.put(key, professionsTag.getString(key));
                }
                order = List.copyOf(nextOrder);
                professions = Map.copyOf(nextProfessions);
                error = "";
                revision++;
            }
            case "player_tags" -> {
                List<String> tags = new ArrayList<>();
                ListTag list = tag.getList("tags", net.minecraft.nbt.Tag.TAG_STRING);
                for (int i = 0; i < list.size(); i++) {
                    tags.add(list.getString(i));
                }
                playerTags = List.copyOf(tags);
                playerName = tag.getString("name");
                error = "";
                revision++;
            }
            case "access_test" -> {
                accessPlayer = tag.getString("player");
                accessEntry = tag.getString("entryId");
                accessState = tag.getString("state");
                accessReason = tag.getString("reason");
                accessStrategy = tag.getString("strategy");
                accessBound = tag.getBoolean("bound");
                List<String> hit = new ArrayList<>();
                ListTag hitTag = tag.getList("hit", net.minecraft.nbt.Tag.TAG_STRING);
                for (int i = 0; i < hitTag.size(); i++) {
                    hit.add(hitTag.getString(i));
                }
                List<String> missing = new ArrayList<>();
                ListTag missingTag = tag.getList("missing", net.minecraft.nbt.Tag.TAG_STRING);
                for (int i = 0; i < missingTag.size(); i++) {
                    missing.add(missingTag.getString(i));
                }
                accessHit = List.copyOf(hit);
                accessMissing = List.copyOf(missing);
                error = "";
                revision++;
            }
            case "dimension_result" -> {
                error = tag.getString("error");
                revision++;
            }
            default -> {
            }
        }
    }

    public static List<String> order() {
        return order;
    }

    public static Map<String, String> professions() {
        return professions;
    }

    public static List<String> playerTags() {
        return playerTags;
    }

    public static String playerName() {
        return playerName;
    }

    public static String error() {
        return error;
    }

    public static String accessPlayer() {
        return accessPlayer;
    }

    public static String accessEntry() {
        return accessEntry;
    }

    public static String accessState() {
        return accessState;
    }

    public static String accessReason() {
        return accessReason;
    }

    public static String accessStrategy() {
        return accessStrategy;
    }

    public static boolean accessBound() {
        return accessBound;
    }

    public static List<String> accessHit() {
        return accessHit;
    }

    public static List<String> accessMissing() {
        return accessMissing;
    }

    public static long revision() {
        return revision;
    }

    static void clear() {
        order = List.of();
        professions = Map.of();
        playerTags = List.of();
        playerName = "";
        error = "";
        accessPlayer = "";
        accessEntry = "";
        accessState = "";
        accessReason = "";
        accessStrategy = "";
        accessBound = false;
        accessHit = List.of();
        accessMissing = List.of();
        revision++;
    }
}
