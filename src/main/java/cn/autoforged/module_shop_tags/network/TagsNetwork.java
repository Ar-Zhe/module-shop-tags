package cn.autoforged.module_shop_tags.network;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.client.ClientTagPanelReceiver;
import cn.autoforged.module_shop_tags.network.handler.TagPanelHandler;
import cn.autoforged.module_shop_tags.network.payload.ClientboundTagPanelPayload;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 附属网络通道注册。
 *
 * <p>通道版本固定为 {@code "1"}；新旧 jar 混用时 NeoForge 会直接报版本不一致，而不是解码崩溃。
 * 客户端处理只在 {@code enqueueWork} 的 lambda 里触达，避免专用服务器解析到客户端类。</p>
 */
@EventBusSubscriber(modid = ModuleShopTags.MODID)
public final class TagsNetwork {

    private TagsNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(
                ClientboundTagPanelPayload.TYPE,
                ClientboundTagPanelPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientTagPanelReceiver.accept(payload)));
        registrar.playToServer(
                ServerboundTagPanelPayload.TYPE,
                ServerboundTagPanelPayload.STREAM_CODEC,
                TagPanelHandler::handle);
    }
}
