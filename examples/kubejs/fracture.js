// kubejs/server_scripts/fracture.js
// IDs must match your AssimpLoader MESH collision profiles. Datapacks override
// script definitions at the next world/server start. These are game defaults.
PhyWorks.destruction('example:fracture_wood_column', JSON.stringify({
  enabled: true,
  meshes: ['Wood*'],
  minDepositedEnergyJ: 1,
  entryScale: 1,
  exitScale: 4,
  maxRadiusM: 0.2,
  fracture: {
    anchored: true,
    toughnessJm2: 1000,
    minimumEnergyJ: 90,
    activationEnergyJ: 350,
    minVolumeM3: 0.000001,
    maxPieces: 8,
    maxGeneration: 4,
    separationEnergyFraction: 0.05
  },
  loads: {
    collisionFracture: true,
    minimumCollisionSpeedMps: 1,
    collisionEnergyFraction: 0.15,
    blastCoupling: 0.25
  }
}));

// A loose prop releases into dynamics on its first admitted hit. Splitting
// still needs enough energy for the selected section and minimum volume.
PhyWorks.destruction('example:loose_can', JSON.stringify({
  enabled: true,
  meshes: ['Can*'],
  minDepositedEnergyJ: 0.1,
  maxRadiusM: 0.025,
  fracture: {
    anchored: false,
    toughnessJm2: 120,
    minimumEnergyJ: 2,
    activationEnergyJ: 8,
    minVolumeM3: 0.00000001,
    maxPieces: 12,
    maxGeneration: 4,
    separationEnergyFraction: 0.04
  },
  loads: {
    collisionFracture: true,
    minimumCollisionSpeedMps: 1.5,
    collisionEnergyFraction: 0.1,
    blastCoupling: 0.1
  }
}));

// NORMAL limits initial fracture to four outputs and disables recursive splits.
// ULTRA permits more outputs and recursive fracture within the profile limits.
// Only an operator command changes this server policy.
// Collision fracture also requires ULTRA. Blast coupling is a bounded game
// approximation, using explosion radius, distance, area and visibility.
console.info('PhyWorks fracture policy mode: ' + PhyWorks.performanceMode());
