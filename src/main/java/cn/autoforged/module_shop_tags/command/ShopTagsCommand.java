package cn.autoforged.module_shop_tags.command;

import cn.autoforged.module_shop.api.access.AccessDecision;
import cn.autoforged.module_shop.api.catalog.ShopScope;
import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.bridge.CompatBootstrap;
import cn.autoforged.module_shop_tags.bridge.TagAccessPolicy;
import cn.autoforged.module_shop_tags.cache.PlayerTagCache;
import cn.autoforged.module_shop_tags.compat.ProviderRegistry;
import cn.autoforged.module_shop_tags.core.cache.TagCacheCore;
import cn.autoforged.module_shop_tags.core.access.Binding;
import cn.autoforged.module_shop_tags.core.batch.ShopScopeRef;
import cn.autoforged.module_shop_tags.core.expr.ConditionInspector;
import cn.autoforged.module_shop_tags.core.model.EffectiveTagSet;
import cn.autoforged.module_shop_tags.core.model.TagKey;
import cn.autoforged.module_shop_tags.storage.BindingRepository;
import cn.autoforged.module_shop_tags.storage.TagStorage;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /shoptags} 诊断命令（OP 2 级，需求 7.5/15.6）。
 *
 * <p>输出分页，单页最多 {@link #PAGE_SIZE} 行；默认只给出摘要，不刷屏。</p>
 */
@EventBusSubscriber(modid = ModuleShopTags.MODID)
public final class ShopTagsCommand {

    private static final int PAGE_SIZE = 20;

    private ShopTagsCommand() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("shoptags")
                .requires(source -> source.hasPermission(2))
                .executes(context -> status(context.getSource()));
        root.then(Commands.literal("status").executes(context -> status(context.getSource())));
        root.then(Commands.literal("reload").executes(context -> {
            TagStorage.reload();
            PlayerTagCache.invalidateAll();
            context.getSource().sendSuccess(() -> Component.translatable("cmd.module_shop_tags.reloaded"), false);
            return Command.SINGLE_SUCCESS;
        }));
        root.then(Commands.literal("tags")
                .then(Commands.argument("player", StringArgumentType.word())
                        .executes(context -> tags(context.getSource(), StringArgumentType.getString(context, "player"), 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(context -> tags(context.getSource(), StringArgumentType.getString(context, "player"),
                                        IntegerArgumentType.getInteger(context, "page"))))));
        root.then(Commands.literal("test")
                .then(Commands.argument("player", StringArgumentType.word())
                        .then(Commands.argument("scope", StringArgumentType.word())
                                .then(Commands.argument("entryId", StringArgumentType.word())
                                        .executes(context -> test(context.getSource(),
                                                StringArgumentType.getString(context, "player"),
                                                StringArgumentType.getString(context, "scope"),
                                                StringArgumentType.getString(context, "entryId")))))));
        event.getDispatcher().register(root);
    }

    private static int status(CommandSourceStack source) {
        StringBuilder out = new StringBuilder();
        out.append("Module-Shop Tags ").append(CompatBootstrap.enabled() ? "ENABLED" : "DISABLED");
        if (!CompatBootstrap.enabled()) {
            out.append(" (").append(CompatBootstrap.detail()).append(')');
        }
        source.sendSuccess(() -> Component.literal(out.toString()), false);
        var providers = cn.autoforged.module_shop_tags.compat.ProviderRegistry.all();
        source.sendSuccess(() -> Component.literal("providers: " + providers.size() + " active"),
                false);
        for (var provider : providers) {
            boolean available;
            try {
                available = provider.available();
            } catch (Throwable error) {
                available = false;
            }
            boolean finalAvailable = available;
            source.sendSuccess(() -> Component.literal(" - " + provider.sourceId() + (finalAvailable ? " [ok]" : " [missing]")), false);
        }
        BindingRepository repository = TagStorage.bindings();
        source.sendSuccess(() -> Component.literal("bindings: " + repository.bindings().size()
                + "  version: " + repository.version()), false);
        TagCacheCore.Stats cache = PlayerTagCache.stats();
        source.sendSuccess(() -> Component.literal("cache: hits=" + cache.hits() + " misses=" + cache.misses()
                + " forced=" + cache.forced() + " computes=" + cache.computes() + " invalidations="
                + cache.invalidations() + " invalidateAlls=" + cache.invalidateAlls() + " cached=" + cache.cached()),
                false);
        ProviderRegistry.ScanStats scans = ProviderRegistry.stats();
        source.sendSuccess(() -> Component.literal("scans: player=" + scans.playerScans() + " item=" + scans.itemScans()
                + " failures=" + scans.failures() + " lastTags=" + scans.lastTags() + " lastMs="
                + (scans.lastNanos() / 1_000_000L)), false);
        source.sendSuccess(() -> Component.literal("files: " + TagStorage.io().root()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int tags(CommandSourceStack source, String name, int page) {
        ServerPlayer target = find(source.getServer(), name);
        if (target == null) {
            source.sendFailure(Component.translatable("cmd.module_shop_tags.player_not_found", name));
            return 0;
        }
        EffectiveTagSet tags = PlayerTagCache.effectiveTags(target, true);
        List<TagKey> all = new ArrayList<>(tags.all());
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int safePage = Math.min(page, pages);
        int from = (safePage - 1) * PAGE_SIZE;
        int to = Math.min(all.size(), from + PAGE_SIZE);
        source.sendSuccess(() -> Component.literal(target.getGameProfile().getName() + " tags: "
                + all.size() + "  page " + safePage + "/" + pages), false);
        for (int i = from; i < to; i++) {
            TagKey key = all.get(i);
            source.sendSuccess(() -> Component.literal(" - " + key.id()), false);
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int test(CommandSourceStack source, String name, String scopeKey, String entryId) {
        ServerPlayer target = find(source.getServer(), name);
        if (target == null) {
            source.sendFailure(Component.translatable("cmd.module_shop_tags.player_not_found", name));
            return 0;
        }
        ShopScopeRef scopeRef = ShopScopeRef.byKey(scopeKey);
        if (scopeRef == null) {
            source.sendFailure(Component.translatable("cmd.module_shop_tags.invalid_scope", scopeKey));
            return 0;
        }
        BindingRepository.Binding binding = TagStorage.bindings().binding(entryId);
        if (binding == null || binding.condition() == null) {
            source.sendSuccess(() -> Component.literal(entryId + ": ALLOW (no binding)"), false);
            return Command.SINGLE_SUCCESS;
        }
        EffectiveTagSet tags = PlayerTagCache.effectiveTags(target, true);
        AccessDecision decision = cn.autoforged.module_shop_tags.core.access.AccessResolver.decide(binding.access(), tags);
        ShopScope scope = cn.autoforged.module_shop_tags.bridge.CatalogScopeIndex.toApi(scopeRef);
        AccessDecision authoritative = new TagAccessPolicy().evaluate(target, scope, entryId,
                net.minecraft.world.item.ItemStack.EMPTY, true);
        source.sendSuccess(() -> Component.literal(entryId + " @ " + scopeRef.key() + " → " + decision.state()
                + (decision.lockReason() == null ? "" : " (" + decision.lockReason().getString() + ")")), false);
        if (authoritative.state() != decision.state()) {
            source.sendSuccess(() -> Component.literal("policy override: " + authoritative.state()), false);
        }
        Set<TagKey> required = ConditionInspector.tagsOf(binding.condition());
        List<TagKey> missing = new ArrayList<>();
        for (TagKey key : required) {
            if (!tags.contains(key)) {
                missing.add(key);
            }
        }
        source.sendSuccess(() -> Component.literal("tags: " + required.size() + " required, " + missing.size() + " missing"), false);
        source.sendSuccess(() -> Component.literal("strategy: " + binding.strategy().key()
                + (binding.lockReason().isBlank() ? "" : "  reason: " + binding.lockReason())), false);
        return Command.SINGLE_SUCCESS;
    }

    private static ServerPlayer find(MinecraftServer server, String name) {
        if (server == null || name == null || name.isBlank()) {
            return null;
        }
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        if (player != null) {
            return player;
        }
        try {
            return server.getPlayerList().getPlayer(java.util.UUID.fromString(name));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
