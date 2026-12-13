package cn.autoforged.module_shop_tags.network;

import cn.autoforged.module_shop_tags.ModuleShopTags;
import cn.autoforged.module_shop_tags.network.handler.TagPanelHandler;
import cn.autoforged.module_shop_tags.network.payload.ClientboundTagPanelPayload;
import cn.autoforged.module_shop_tags.network.payload.ServerboundTagPanelPayload;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * 附属网络通道注册（Forge 1.20.1 SimpleChannel）。
 *
 * <p>通道版本固定为 {@code "1"}；新旧 jar 混用时握手会直接报版本不一致，而不是解码崩溃。
 * 客户端处理只在 {@code enqueueWork} 的 lambda 里触达，并用 {@link DistExecutor} 隔离，
 * 避免专用服务器解析到客户端类。</p>
 */
public final class TagsNetwork {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(ModuleShopTags.MODID, "main"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(PROTOCOL::equals)
            .serverAcceptedVersions(PROTOCOL::equals)
            .simpleChannel();

    private TagsNetwork() {
    }

    /** 幂等注册：重复调用只会命中同一条消息 id。 */
    public static void register() {
        CHANNEL.messageBuilder(ClientboundTagPanelPayload.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClientboundTagPanelPayload::encode)
                .decoder(ClientboundTagPanelPayload::decode)
                .consumerMainThread((payload, contextSupplier) -> {
                    NetworkEvent.Context context = contextSupplier.get();
                    context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                            () -> () -> cn.autoforged.module_shop_tags.client.ClientTagPanelReceiver.accept(payload)));
                    context.setPacketHandled(true);
                })
                .add();
        CHANNEL.messageBuilder(ServerboundTagPanelPayload.class, 1, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ServerboundTagPanelPayload::encode)
                .decoder(ServerboundTagPanelPayload::decode)
                .consumerMainThread((payload, contextSupplier) -> {
                    NetworkEvent.Context context = contextSupplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            TagPanelHandler.handle(payload, context.getSender());
                        }
                    });
                    context.setPacketHandled(true);
                })
                .add();
    }
}
