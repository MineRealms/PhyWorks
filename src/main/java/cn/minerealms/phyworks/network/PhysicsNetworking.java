package cn.minerealms.phyworks.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

//? if forge {
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class PhysicsNetworking {
    private static final String VERSION="3";
    private static final SimpleChannel CHANNEL=NetworkRegistry.ChannelBuilder.named(net.minecraft.resources.ResourceLocation.tryParse("phyworks:impacts"))
            .networkProtocolVersion(()->VERSION).clientAcceptedVersions(NetworkRegistry.acceptMissingOr(VERSION::equals))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(VERSION::equals)).simpleChannel();
    public static void register(){
        CHANNEL.messageBuilder(ImpactPacket.class,0,NetworkDirection.PLAY_TO_CLIENT).encoder(ImpactPacket::encode).decoder(ImpactPacket::decode)
                .consumerMainThread((packet,context)->{
                    cn.minerealms.phyworks.client.ImpactClientEffects.receive(packet);context.get().setPacketHandled(true);
                }).add();
        CHANNEL.messageBuilder(DamagePacket.class,1,NetworkDirection.PLAY_TO_CLIENT).encoder(DamagePacket::encode).decoder(DamagePacket::decode)
                .consumerMainThread((packet,context)->{
                    cn.minerealms.phyworks.client.DamageClient.receive(packet);context.get().setPacketHandled(true);
                }).add();
        CHANNEL.messageBuilder(FragmentPosePacket.class,2,NetworkDirection.PLAY_TO_CLIENT).encoder(FragmentPosePacket::encode).decoder(FragmentPosePacket::decode)
                .consumerMainThread((packet,context)->{cn.minerealms.phyworks.client.DamageClient.pose(packet);context.get().setPacketHandled(true);}).add();
    }
    private static void send(ServerPlayer player,ImpactPacket packet){
        if(CHANNEL.isRemotePresent(player.connection.connection))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);
    }
    public static boolean supportsDamage(ServerPlayer player){return CHANNEL.isRemotePresent(player.connection.connection);}
    public static void sendDamage(ServerPlayer player,DamagePacket packet){if(supportsDamage(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);}
    public static void sendPose(ServerPlayer player,FragmentPosePacket packet){if(supportsDamage(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);}
//?}
//? if neoforge {
/*public final class PhysicsNetworking {
    @net.neoforged.fml.common.EventBusSubscriber(modid="phyworks",bus=net.neoforged.fml.common.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @net.neoforged.bus.api.SubscribeEvent public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event){
            var registrar=event.registrar("3").optional();
            registrar.playToClient(ImpactPacket.TYPE,ImpactPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.ImpactClientEffects.receive(packet)));
            registrar.playToClient(DamagePacket.TYPE,DamagePacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.DamageClient.receive(packet)));
            registrar.playToClient(FragmentPosePacket.TYPE,FragmentPosePacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.DamageClient.pose(packet)));
        }
    }
    public static void register(){}
    private static void send(ServerPlayer player,ImpactPacket packet){
        if(player.connection.hasChannel(ImpactPacket.TYPE))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);
    }
    public static boolean supportsDamage(ServerPlayer player){return player.connection.hasChannel(DamagePacket.TYPE);}
    public static void sendDamage(ServerPlayer player,DamagePacket packet){if(supportsDamage(player))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);}
    public static void sendPose(ServerPlayer player,FragmentPosePacket packet){if(player.connection.hasChannel(FragmentPosePacket.TYPE))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);}
*///?}
    private static long sent;
    public static void broadcast(ServerLevel level,ImpactPacket packet){
        for(ServerPlayer player:level.players())if(player.distanceToSqr(packet.contact().x(),packet.contact().y(),packet.contact().z())<=96*96){send(player,packet);sent++;}
    }
    public static long sent(){return sent;}
    public static void reset(){sent=0;}
    private PhysicsNetworking(){}
}
