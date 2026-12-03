package cn.minerealms.phyworks.geometry;

/** Frozen material-region fracture work and bounded decomposition policy. SI units. */
public record FractureSettings(boolean anchored,double toughnessJm2,double minimumEnergyJ,double minVolumeM3,
                               int maxPieces,int maxGeneration,double separationEnergyFraction,double activationEnergyJ) {
    public static final FractureSettings DEFAULT=new FractureSettings(true,1000,90,1e-6,8,4,.05);
    public FractureSettings(boolean anchored,double toughnessJm2,double minimumEnergyJ,double minVolumeM3,
                            int maxPieces,int maxGeneration,double separationEnergyFraction){
        this(anchored,toughnessJm2,minimumEnergyJ,minVolumeM3,maxPieces,maxGeneration,separationEnergyFraction,minimumEnergyJ);
    }
    public FractureSettings {
        if(!Double.isFinite(toughnessJm2)||toughnessJm2<=0||toughnessJm2>1e9
                ||!Double.isFinite(minimumEnergyJ)||minimumEnergyJ<0||minimumEnergyJ>1e9
                ||!Double.isFinite(minVolumeM3)||minVolumeM3<1e-10||minVolumeM3>100
                ||maxPieces<2||maxPieces>16||maxGeneration<1||maxGeneration>8
                ||!Double.isFinite(activationEnergyJ)||activationEnergyJ<minimumEnergyJ||activationEnergyJ>1e9
                ||!Double.isFinite(separationEnergyFraction)||separationEnergyFraction<0||separationEnergyFraction>.25)
            throw new IllegalArgumentException("Invalid fracture settings");
    }
}
