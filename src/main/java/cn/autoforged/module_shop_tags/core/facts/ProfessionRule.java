package cn.autoforged.module_shop_tags.core.facts;

/**
 * 职业通用规则（需求 9.8 / 设计 D6）。
 *
 * <p>把"来源事实"映射成"当前职业"，作为独立维度；一个玩家同一时刻只有一个职业值。
 * 运行期派生结果不写回配置，配置里持久化的只有规则本身与管理员显式指派。</p>
 *
 * @param id 规则标识（同一文件内唯一）
 * @param enabled 是否启用；禁用规则不参与匹配
 * @param priority 优先级，数值越大越先；同一优先级命中不同职业视为冲突
 * @param source 事实来源，如 {@code entity_tag}、{@code player_nbt}、{@code permission}
 * @param selector 选择器：标签、NBT 路径或权限节点
 * @param match 匹配方式
 * @param profession 命中后得到的职业值
 */
public record ProfessionRule(String id, boolean enabled, int priority, String source, String selector,
        Match match, String profession) {

    public static final int MIN_PRIORITY = -1000;
    public static final int MAX_PRIORITY = 1000;
    public static final int MAX_TEXT = 128;
    public static final int MAX_RULES = 256;

    /** 匹配方式；{@link #PRESENT} 只要求来源有任意事实，忽略选择器。 */
    public enum Match {
        EQUALS, PREFIX, SUFFIX, CONTAINS, PRESENT;

        public static Match parse(String text) {
            if (text == null) {
                return EQUALS;
            }
            for (Match value : values()) {
                if (value.name().equalsIgnoreCase(text.trim())) {
                    return value;
                }
            }
            return null;
        }

        /** 判断一条事实值是否命中选择器。 */
        public boolean test(String value, String selector) {
            if (value == null) {
                return false;
            }
            return switch (this) {
                case EQUALS -> value.equals(selector);
                case PREFIX -> selector != null && !selector.isEmpty() && value.startsWith(selector);
                case SUFFIX -> selector != null && !selector.isEmpty() && value.endsWith(selector);
                case CONTAINS -> selector != null && !selector.isEmpty() && value.contains(selector);
                case PRESENT -> true;
            };
        }
    }

    /** 合法性：标识/来源/职业非空，选择器与长度受限；非法规则读入时被隔离而不是猜默认值。 */
    public boolean valid() {
        if (this.id == null || this.id.isBlank() || this.id.length() > MAX_TEXT) {
            return false;
        }
        if (this.source == null || this.source.isBlank() || this.source.length() > MAX_TEXT) {
            return false;
        }
        if (this.profession == null || this.profession.isBlank() || this.profession.length() > MAX_TEXT) {
            return false;
        }
        if (this.match == null) {
            return false;
        }
        if (this.match != Match.PRESENT && (this.selector == null || this.selector.isBlank())) {
            return false;
        }
        if (this.selector != null && this.selector.length() > MAX_TEXT * 4) {
            return false;
        }
        return this.priority >= MIN_PRIORITY && this.priority <= MAX_PRIORITY;
    }
}
