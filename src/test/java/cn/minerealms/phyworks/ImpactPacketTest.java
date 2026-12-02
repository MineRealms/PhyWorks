package cn.minerealms.phyworks;

import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.network.ImpactPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ImpactPacketTest {
    @Test void packetKeepsRemoteTrajectoryAndMaterialWithBoundedSize() {
        var packet=new ImpactPacket(ResourceLocation.tryParse("minecraft:overworld"),12,UUID.randomUUID(),
                new Vector3(100,70,100),new Vector3(0,0,20),new Vector3(100,70,100),new Vector3(0,0,-1),"phyworks:steel",2,640,200);
        var buffer=new FriendlyByteBuf(Unpooled.buffer());
        try {
            ImpactPacket.encode(packet,buffer);assertTrue(buffer.readableBytes()<512);
            assertEquals(packet,ImpactPacket.decode(buffer));assertEquals(0,buffer.readableBytes());
        }finally{buffer.release();}
        assertThrows(IllegalArgumentException.class,()->new ImpactPacket(packet.dimension(),12,packet.entityUuid(),
                packet.position(),packet.velocity(),packet.contact(),packet.normal(),packet.material(),8,640,200));
        assertThrows(IllegalArgumentException.class,()->new ImpactPacket(packet.dimension(),12,packet.entityUuid(),
                packet.position(),packet.velocity(),packet.contact(),packet.normal(),packet.material(),1,640,800));
    }
}
