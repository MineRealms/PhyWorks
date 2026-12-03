package cn.minerealms.phyworks.geometry;

import cn.minerealms.phyworks.api.Vector3;
import java.util.Objects;

/** One server-adjudicated impact in the original mesh's local coordinates. */
public record FractureLoad(FractureSettings settings,double depositedJ,double densityKgM3,Vector3 contact,
                           Vector3 direction,Vector3 impulse,long seed,int pieceBudget,boolean failureAllowed) {
    public FractureLoad(FractureSettings settings,double depositedJ,double densityKgM3,Vector3 contact,
                        Vector3 direction,Vector3 impulse,long seed,int pieceBudget){
        this(settings,depositedJ,densityKgM3,contact,direction,impulse,seed,pieceBudget,true);
    }
    public FractureLoad {
        Objects.requireNonNull(settings);Objects.requireNonNull(contact);Objects.requireNonNull(direction);Objects.requireNonNull(impulse);
        if(!Double.isFinite(depositedJ)||depositedJ<0||depositedJ>1e12
                ||!Double.isFinite(densityKgM3)||densityKgM3<.001||densityKgM3>1e6
                ||Math.abs(direction.length()-1)>1e-6||contact.length()>16384||impulse.length()>1e8
                ||pieceBudget<2||pieceBudget>16)throw new IllegalArgumentException("Invalid fracture impact");
    }
}
