package cn.minerealms.phyworks.api;

/** Local impact response inputs in SI units. Presets are game approximations, not calibrated test data. */
public record DamageProperties(Kind kind,double tensileStrengthMPa,double fractureEnergyJm2,
                               double specificHeatJkgK,double meltingKelvin) {
    public enum Kind {SOFT,WOOD,STONE,GLASS,METAL}
    public DamageProperties {
        if(kind==null||!Double.isFinite(tensileStrengthMPa)||tensileStrengthMPa<.0001||tensileStrengthMPa>100000
                ||!Double.isFinite(fractureEnergyJm2)||fractureEnergyJm2<.001||fractureEnergyJm2>1e8
                ||!Double.isFinite(specificHeatJkgK)||specificHeatJkgK<1||specificHeatJkgK>100000
                ||!Double.isFinite(meltingKelvin)||meltingKelvin<294||meltingKelvin>100000)
            throw new IllegalArgumentException("Invalid local damage properties");
    }
    public static DamageProperties defaults(PhysicsMaterial.ImpactEffect effect,float density){
        return switch(effect){
            case NONE->new DamageProperties(Kind.SOFT,.01,10,2000,1000);
            case WOOD->new DamageProperties(Kind.WOOD,4,250,1600,1000);
            case STONE->new DamageProperties(Kind.STONE,3,100,880,1800);
            case GLASS->new DamageProperties(Kind.GLASS,40,8,800,1700);
            case SPARKS->density<4000?new DamageProperties(Kind.METAL,160,20000,900,933):new DamageProperties(Kind.METAL,400,50000,490,1800);
            default->new DamageProperties(Kind.STONE,3,100,880,1800);
        };
    }
}
