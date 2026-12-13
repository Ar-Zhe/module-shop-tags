package cn.autoforged.module_shop_tags.client;

import net.minecraft.nbt.CompoundTag;

/**
 * 最近一次标签管理操作的结果（成功/错误码），供两个界面显示。
 *
 * <p>只保存展示所需字段；真正的定义列表仍以服务端回推的快照为准，客户端不本地改列表。</p>
 */
public final class ClientTagResultState {

    private static volatile boolean ok;
    private static volatile String target = "";
    private static volatile String key = "";
    private static volatile String error = "";
    private static volatile int usage;
    private static volatile boolean stageAdded;
    private static volatile boolean pending;
    private static volatile long pendingSince;
    private static volatile long revision;

    private ClientTagResultState() {
    }

    public static boolean ok() {
        return ok;
    }

    public static String target() {
        return target;
    }

    public static String key() {
        return key;
    }

    public static String error() {
        return error;
    }

    public static int usage() {
        return usage;
    }

    public static boolean stageAdded() {
        return stageAdded;
    }

    public static boolean pending() {
        return pending;
    }

    /** 发出写请求后超过 5 秒仍无回包，通常是未解锁管理端/没有权限，服务端会静默丢弃。 */
    public static boolean timedOut() {
        return pending && System.currentTimeMillis() - pendingSince > 5000L;
    }

    public static long revision() {
        return revision;
    }

    public static synchronized void apply(CompoundTag payload) {
        pending = false;
        ok = payload.getBoolean("ok");
        target = payload.getString("target");
        key = payload.getString("key");
        error = payload.getString("error");
        usage = payload.getInt("usage");
        stageAdded = payload.getBoolean("stageAdded");
        revision++;
    }

    public static synchronized void markPending() {
        pending = true;
        pendingSince = System.currentTimeMillis();
        error = "";
        revision++;
    }

    /** 客户端本地失败（例如请求没能发出），不等待服务端回包。 */
    public static synchronized void fail(String code) {
        pending = false;
        ok = false;
        target = "";
        key = "";
        error = code == null ? "" : code;
        usage = 0;
        stageAdded = false;
        revision++;
    }

    public static synchronized void clear() {
        pending = false;
        ok = false;
        target = "";
        key = "";
        error = "";
        usage = 0;
        stageAdded = false;
        revision++;
    }
}
