package cn.minerealms.phyworks.mixin;

import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import java.util.List;
import java.util.Set;

public final class PhyWorksMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        var list = LoadingModList.get();
        if (list != null && list.getModFileById("visceral_block_holes") != null) {
            org.slf4j.LoggerFactory.getLogger("PhyWorks").warn("TaCZ-Ballistic owns the TaCZ trace hooks; PhyWorks TaCZ adapter is disabled to avoid conflicting redirects");
            return false;
        }
        var file = list == null ? null : list.getModFileById("tacz");
        return file != null && file.getMods().stream().anyMatch(mod -> mod.getModId().equals("tacz")
                && (mod.getVersion().toString().startsWith("1.1.8") || mod.getVersion().toString().startsWith("1.2.0")));
    }
    @Override public void acceptTargets(Set<String> targets, Set<String> others) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) { }
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) { }
}
