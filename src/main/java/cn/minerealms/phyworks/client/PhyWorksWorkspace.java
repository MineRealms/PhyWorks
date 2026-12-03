package cn.minerealms.phyworks.client;

import cn.minerealms.assimploader.client.ui.LookDevNavigation;
import cn.minerealms.assimploader.client.ui.WorkbenchPageRegistry;
import cn.minerealms.phyworks.PhyWorks;
import java.util.List;

/** Consumer-owned workspace pages; AssimpLoader only owns the navigation shell. */
public final class PhyWorksWorkspace {
    public static final WorkbenchPageRegistry.Key COLLISION=key("collision");
    public static final WorkbenchPageRegistry.Key MATERIALS=key("materials");
    public static final WorkbenchPageRegistry.Key BALLISTICS=key("ballistics");
    public static final WorkbenchPageRegistry.Key DESTRUCTION=key("destruction");
    public static final WorkbenchPageRegistry.Key DEBUG=key("debug");
    private static boolean registered;

    static void register(){
        if(registered)return;
        LookDevNavigation.registerModule(new WorkbenchPageRegistry.Module(PhyWorks.MOD_ID,"PhyWorks",200));
        var keys=List.of(COLLISION,MATERIALS,BALLISTICS,DESTRUCTION,DEBUG);
        String[] titles={"Collision","Materials","Ballistics","Destruction","Debug"};
        for(int i=0;i<keys.size();i++){
            var page=keys.get(i);String title=titles[i];
            LookDevNavigation.registerPage(new WorkbenchPageRegistry.Page<>(page,title,i*10,()->new PhyWorksWorkspaceScreen(page,title)));
        }
        registered=true;
        PhyWorks.LOGGER.info("Registered PhyWorks LookDev pages: Collision, Materials, Ballistics, Destruction, Debug");
    }

    private static WorkbenchPageRegistry.Key key(String page){return new WorkbenchPageRegistry.Key(PhyWorks.MOD_ID,page);}
    private PhyWorksWorkspace(){}
}
