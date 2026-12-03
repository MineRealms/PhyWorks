const PhyWorksSmoke = Java.loadClass('cn.minerealms.phyworks.compat.kubejs.KubeJSSmoke');
PhyWorks.material('phyworks_smoke:wood', JSON.stringify({densityKgM3: 650}));
PhyWorks.beforeImpact('phyworks_smoke:before', event => PhyWorksSmoke.before(event));
PhyWorks.afterImpact('phyworks_smoke:after', event => PhyWorksSmoke.after(event));
console.info('PHYWORKS_KUBEJS_BINDINGS_READY');
