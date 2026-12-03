package cn.minerealms.phyworks.api;

/** Server-wide simulation quality; independent of a profile's CUBE/MESH representation. */
public enum PerformanceMode {
    NORMAL(30, 2, 4, 1, 1, 4, 5),
    ULTRA(120, 8, 16, 4, 2, 8, 2);

    private final int hz, substeps, positionIterations, velocityIterations, damageJobs, terrainCells, posePeriod;
    PerformanceMode(int hz,int substeps,int positionIterations,int velocityIterations,int damageJobs,int terrainCells,int posePeriod) {
        this.hz=hz;this.substeps=substeps;this.positionIterations=positionIterations;this.velocityIterations=velocityIterations;
        this.damageJobs=damageJobs;this.terrainCells=terrainCells;this.posePeriod=posePeriod;
    }
    public double fixedStepSeconds(){return 1.0/hz;}
    public int hz(){return hz;}
    public int maxSubsteps(){return substeps;}
    public int positionIterations(){return positionIterations;}
    public int velocityIterations(){return velocityIterations;}
    public int damageJobsPerTick(){return damageJobs;}
    public int terrainCellsPerTick(){return terrainCells;}
    public int posePeriodTicks(){return posePeriod;}
}
