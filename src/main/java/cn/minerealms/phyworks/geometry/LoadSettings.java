package cn.minerealms.phyworks.geometry;

/** Optional non-projectile loading; fractions are author-controlled game approximations. */
public record LoadSettings(boolean collisionFracture,double minimumCollisionSpeedMps,double collisionEnergyFraction,double blastCoupling) {
    public static final LoadSettings DEFAULT=new LoadSettings(false,1,.15,0);
    public LoadSettings {
        if(!Double.isFinite(minimumCollisionSpeedMps)||minimumCollisionSpeedMps<.1||minimumCollisionSpeedMps>1000
                ||!Double.isFinite(collisionEnergyFraction)||collisionEnergyFraction<0||collisionEnergyFraction>1
                ||!Double.isFinite(blastCoupling)||blastCoupling<0||blastCoupling>1)throw new IllegalArgumentException("Invalid physical load settings");
    }
}
