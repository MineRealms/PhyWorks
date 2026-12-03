// kubejs/server_scripts/phyworks.js
PhyWorks.material('example:oak', JSON.stringify({
  densityKgM3: 700, hardnessMPa: 20, yieldStrengthMPa: 10,
  penetrationResistance: 0.35, ricochetAngleDegrees: 10,
  spallFactor: 0.12, fragmentationThresholdJ: 90, impactEffect: 'WOOD'
}));
PhyWorks.projectile('tacz:9mm', JSON.stringify({massGrams: 8, diameterMm: 9, penetrationFactor: 1, ricochetRetention: 0.45}));
PhyWorks.destruction('example:wood_column', JSON.stringify({
  enabled: true, meshes: ['Wood*'], entryScale: 1, exitScale: 4,
  support: {normal: [0, 1, 0], offsetM: 0.65, toughnessJm2: 12000,
    minimumEnergyJ: 500, influenceM: 0.4, minVolumeM3: 0.001}
}));

PhyWorks.beforeImpact('example:wood_response', event => {
  if (event.contact().hit().materialId() === 'example:oak') {
    event.resistanceScale(0.9);
  }
});
PhyWorks.afterImpact('example:impact_log', event => {
  // Optional diagnostics; avoid per-hit chat or expensive scripts on busy servers.
  if (event.result().response().name() === 'RICOCHET') {
    console.info('PhyWorks ricochet: ' + event.result().remainingEnergyJ() + ' J');
  }
});

console.info('PhyWorks server performance: ' + PhyWorks.performanceMode());
