package cn.minerealms.phyworks.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

//? if forge {
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class PhysicsNetworking {
    private static final String VERSION="8";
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
        CHANNEL.messageBuilder(PerformancePacket.class,3,NetworkDirection.PLAY_TO_CLIENT).encoder(PerformancePacket::encode).decoder(PerformancePacket::decode)
                .consumerMainThread((packet,context)->{cn.minerealms.phyworks.client.ClientPerformance.receive(packet);context.get().setPacketHandled(true);}).add();
        CHANNEL.messageBuilder(ImpactEffectPacket.class,4,NetworkDirection.PLAY_TO_CLIENT).encoder(ImpactEffectPacket::encode).decoder(ImpactEffectPacket::decode)
                .consumerMainThread((packet,context)->{cn.minerealms.phyworks.client.ClientPerformance.receive(packet);context.get().setPacketHandled(true);}).add();
        CHANNEL.messageBuilder(ReplicationCheckPacket.class,5,NetworkDirection.PLAY_TO_CLIENT).encoder(ReplicationCheckPacket::encode).decoder(ReplicationCheckPacket::decode)
                .consumerMainThread((packet,context)->{cn.minerealms.phyworks.client.ReplicationClientSmoke.receive(packet);context.get().setPacketHandled(true);}).add();
        CHANNEL.messageBuilder(ReplicationAckPacket.class,6,NetworkDirection.PLAY_TO_SERVER).encoder(ReplicationAckPacket::encode).decoder(ReplicationAckPacket::decode)
                .consumerMainThread((packet,context)->{var player=context.get().getSender();if(player!=null)cn.minerealms.phyworks.minecraft.ReplicationSmoke.ack(player,packet);context.get().setPacketHandled(true);}).add();
        CHANNEL.messageBuilder(DebrisBurstPacket.class,7,NetworkDirection.PLAY_TO_CLIENT).encoder(DebrisBurstPacket::encode).decoder(DebrisBurstPacket::decode)
                .consumerMainThread((packet,context)->{cn.minerealms.phyworks.client.DebrisClient.receive(packet);context.get().setPacketHandled(true);}).add();
    }
    private static void send(ServerPlayer player,ImpactPacket packet){
        if(CHANNEL.isRemotePresent(player.connection.connection))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);
    }
    public static boolean supportsDamage(ServerPlayer player){return CHANNEL.isRemotePresent(player.connection.connection);}
    public static void sendDamage(ServerPlayer player,DamagePacket packet){if(supportsDamage(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);}
    public static void sendPose(ServerPlayer player,FragmentPosePacket packet){if(supportsDamage(player)){CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);cn.minerealms.phyworks.minecraft.ReplicationSmoke.sentPose(player,packet);}}
    public static void sendPerformance(ServerPlayer player,cn.minerealms.phyworks.api.PerformanceMode mode){if(supportsDamage(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),new PerformancePacket(mode));}
    public static boolean sendEffect(ServerPlayer player,ImpactEffectPacket packet){if(!supportsDamage(player))return false;CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);return true;}
    public static boolean sendDebris(ServerPlayer player,DebrisBurstPacket packet){if(!supportsDamage(player))return false;CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);cn.minerealms.phyworks.minecraft.ReplicationSmoke.sentDebris(player,packet);return true;}
    public static void sendReplicationCheck(ServerPlayer player,ReplicationCheckPacket packet){if(supportsDamage(player))CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);}
    public static void sendReplicationAck(ReplicationAckPacket packet){CHANNEL.sendToServer(packet);}
//?}
//? if neoforge {
/*public final class PhysicsNetworking {
    @net.neoforged.fml.common.EventBusSubscriber(modid="phyworks",bus=net.neoforged.fml.common.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @net.neoforged.bus.api.SubscribeEvent public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event){
            var registrar=event.registrar("8").optional();
            registrar.playToClient(ImpactPacket.TYPE,ImpactPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.ImpactClientEffects.receive(packet)));
            registrar.playToClient(DamagePacket.TYPE,DamagePacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.DamageClient.receive(packet)));
            registrar.playToClient(FragmentPosePacket.TYPE,FragmentPosePacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.DamageClient.pose(packet)));
            registrar.playToClient(PerformancePacket.TYPE,PerformancePacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.ClientPerformance.receive(packet)));
            registrar.playToClient(ImpactEffectPacket.TYPE,ImpactEffectPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.ClientPerformance.receive(packet)));
            registrar.playToClient(DebrisBurstPacket.TYPE,DebrisBurstPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.DebrisClient.receive(packet)));
            registrar.playToClient(ReplicationCheckPacket.TYPE,ReplicationCheckPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->cn.minerealms.phyworks.client.ReplicationClientSmoke.receive(packet)));
            registrar.playToServer(ReplicationAckPacket.TYPE,ReplicationAckPacket.STREAM_CODEC,
                    (packet,context)->context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)cn.minerealms.phyworks.minecraft.ReplicationSmoke.ack(player,packet);}));
        }
    }
    public static void register(){}
    private static void send(ServerPlayer player,ImpactPacket packet){
        if(player.connection.hasChannel(ImpactPacket.TYPE))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);
    }
    public static boolean supportsDamage(ServerPlayer player){return player.connection.hasChannel(DamagePacket.TYPE);}
    public static void sendDamage(ServerPlayer player,DamagePacket packet){if(supportsDamage(player))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);}
    public static void sendPose(ServerPlayer player,FragmentPosePacket packet){if(player.connection.hasChannel(FragmentPosePacket.TYPE)){net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);cn.minerealms.phyworks.minecraft.ReplicationSmoke.sentPose(player,packet);}}
    public static void sendPerformance(ServerPlayer player,cn.minerealms.phyworks.api.PerformanceMode mode){if(player.connection.hasChannel(PerformancePacket.TYPE))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new PerformancePacket(mode));}
    public static boolean sendEffect(ServerPlayer player,ImpactEffectPacket packet){if(!player.connection.hasChannel(ImpactEffectPacket.TYPE))return false;net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);return true;}
    public static boolean sendDebris(ServerPlayer player,DebrisBurstPacket packet){if(!player.connection.hasChannel(DebrisBurstPacket.TYPE))return false;net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);cn.minerealms.phyworks.minecraft.ReplicationSmoke.sentDebris(player,packet);return true;}
    public static void sendReplicationCheck(ServerPlayer player,ReplicationCheckPacket packet){if(player.connection.hasChannel(ReplicationCheckPacket.TYPE))net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,packet);}
    public static void sendReplicationAck(ReplicationAckPacket packet){net.neoforged.neoforge.network.PacketDistributor.sendToServer(packet);}
*///?}
    private static long sent;
    public static void broadcast(ServerLevel level,ImpactPacket packet){
        for(ServerPlayer player:level.players())if(player.distanceToSqr(packet.contact().x(),packet.contact().y(),packet.contact().z())<=96*96){send(player,packet);sent++;}
    }
    public static long sent(){return sent;}
    public static void reset(){sent=0;}
    private PhysicsNetworking(){}
}
