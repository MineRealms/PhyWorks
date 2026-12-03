package cn.minerealms.phyworks.client;

import cn.minerealms.assimploader.client.ui.FlatUi;
import cn.minerealms.assimploader.client.ui.LookDevNavigation;
import cn.minerealms.assimploader.client.ui.WorkbenchPageRegistry;
import cn.minerealms.assimploader.workbench.client.ModelWorkbenchScreen;
import cn.minerealms.assimploader.workbench.client.WorkbenchExtensions;
import cn.minerealms.assimploader.collision.MeshCollisionClientCache;
import cn.minerealms.phyworks.minecraft.DestructionProfiles;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The physics pages edit the same selected project and extension data as the model inspector. */
final class PhyWorksWorkspaceScreen extends Screen {
    private record Label(String text,int x,int y,int color){}
    private interface Control {void build(int x,int y,int width);}
    private final WorkbenchPageRegistry.Key page;
    private final List<Label> labels=new ArrayList<>();
    private final List<Control> controls=new ArrayList<>();
    private WorkbenchExtensions.Context context;
    private int offset,pageSize,pages,left,span,top;
    private String status="",lastMode="";
    private long revision;
    private final java.util.Map<String,EditBox> fields=new java.util.LinkedHashMap<>();
    private EditBox lastEdited;

    PhyWorksWorkspaceScreen(WorkbenchPageRegistry.Key page,String title){super(Component.literal("PhyWorks / "+title));this.page=page;}

    @Override protected void init(){
        labels.clear();controls.clear();fields.clear();lastEdited=null;context=LookDevNavigation.modelContext();
        span=Math.max(100,Math.min(900,width-32));left=(width-span)/2;top=112;
        LookDevNavigation.install(this,this::addRenderableWidget,page);
        addRenderableWidget(FlatUi.icon(left,58,FlatUi.Icon.OPEN,Component.literal("Open model editor"),button->openEditor()));
        var save=addRenderableWidget(FlatUi.icon(left+30,58,FlatUi.Icon.SAVE,Component.literal("Save physics project"),button->save()));save.active=context!=null;
        labels.add(new Label(context==null?"No model project":assetLabel(),left+68,67,FlatUi.TEXT));
        if(page.equals(PhyWorksWorkspace.DEBUG))runtimeControls();
        if(context!=null){
            revision=context.session().revision();
            var extension=WorkbenchExtensions.get("phyworks");
            var panel=extension.panels(context).stream().filter(value->value.id().equals(page.page())).findFirst().orElseThrow();
            // Runtime mode and the local preference are also present without a selected asset.
            panel.build(new Inspector(page.equals(PhyWorksWorkspace.DEBUG)));
            if(page.equals(PhyWorksWorkspace.DESTRUCTION))loadControls();
        }else if(!page.equals(PhyWorksWorkspace.DEBUG)){
            controls.add((x,y,w)->labels.add(new Label("No model project",x,y+8,FlatUi.MUTED)));
            controls.add((x,y,w)->addRenderableWidget(FlatUi.button(x,y,w,26,Component.literal("Open model editor"),button->openEditor())));
        }
        int columns=span>=580?2:1;
        int rows=Math.max(1,(height-top-48)/54);pageSize=rows*columns;pages=Math.max(1,(controls.size()+pageSize-1)/pageSize);
        offset=Math.max(0,Math.min(offset,pages-1));int cell=(span-(columns-1)*20)/columns;
        for(int i=0;i<pageSize&&offset*pageSize+i<controls.size();i++)controls.get(offset*pageSize+i).build(left+(i%columns)*(cell+20),top+(i/columns)*54,cell);
        if(pages>1){
            var previous=addRenderableWidget(FlatUi.icon(left,height-34,FlatUi.Icon.PREVIOUS,Component.literal("Previous settings"),button->{offset--;rebuildWidgets();}));previous.active=offset>0;
            var next=addRenderableWidget(FlatUi.icon(left+30,height-34,FlatUi.Icon.NEXT,Component.literal("Next settings"),button->{offset++;rebuildWidgets();}));next.active=offset+1<pages;
            labels.add(new Label((offset+1)+" / "+pages,left+68,height-24,FlatUi.MUTED));
        }
        lastMode=ClientPerformance.modeLabel();
    }

    private String assetLabel(){
        String asset=context.scene().getSourceResource()==null?context.session().document().assetId():context.scene().getSourceResource().toString();
        return FlatUi.clip(font,asset+(context.session().dirty()?" *":""),Math.max(1,span-68));
    }

    private void runtimeControls(){
        controls.add((x,y,w)->labels.add(new Label("Server performance: "+ClientPerformance.modeLabel(),x,y+8,FlatUi.TEXT)));
        select("Local impact effects",List.of("FULL","REDUCED","MINIMAL"),ClientPerformance.effects().name(),ClientPerformance::effects);
        field("Debris lifetime seconds",Double.toString(ClientPerformance.debrisLifetimeSeconds()),value->ClientPerformance.debrisLifetimeSeconds(Double.parseDouble(value)));
        field("Maximum local debris",Integer.toString(ClientPerformance.debrisMaxFragments()),value->ClientPerformance.debrisMaxFragments(Integer.parseInt(value)));
        field("Debris steps per frame",Integer.toString(ClientPerformance.debrisStepBudget()),value->ClientPerformance.debrisStepBudget(Integer.parseInt(value)));
        var mc=net.minecraft.client.Minecraft.getInstance();
        controls.add((x,y,w)->labels.add(new Label("Connection: "+(mc.getConnection()==null?"Disconnected":mc.isLocalServer()?"Integrated server":"Multiplayer"),x,y+8,FlatUi.TEXT)));
        controls.add((x,y,w)->labels.add(new Label("Collision snapshot: "+(MeshCollisionClientCache.session()==null?"Unavailable":"Received"),x,y+8,FlatUi.TEXT)));
        controls.add((x,y,w)->labels.add(new Label("Shaders: "+(cn.minerealms.assimploader.compat.OculusCompat.isShadersActive()?"Active":"Disabled"),x,y+8,FlatUi.TEXT)));
    }

    private void loadControls(){
        JsonObject config=physicsConfig(),policy=config.has("destruction")?config.getAsJsonObject("destruction"):new JsonObject();
        var ui=new Inspector(false);var settings=DestructionProfiles.parse(policy).loads();
        ui.toggle("Physical loads",()->policy.has("loads"),()->editLoads(loads->{
            if(loads.has("loads"))loads.remove("loads");else loads.add("loads",new JsonObject());
        }));
        if(!policy.has("loads"))return;
        ui.toggle("Collision fracture",settings::collisionFracture,()->load("collisionFracture",!settings.collisionFracture()));
        ui.number("Minimum collision speed m/s",(float)settings.minimumCollisionSpeedMps(),value->load("minimumCollisionSpeedMps",Math.max(.1f,Math.min(1000,value))));
        ui.number("Collision energy fraction",(float)settings.collisionEnergyFraction(),value->load("collisionEnergyFraction",Math.max(0,Math.min(1,value))));
        ui.number("Blast coupling",(float)settings.blastCoupling(),value->load("blastCoupling",Math.max(0,Math.min(1,value))));
    }

    private void load(String name,Object value){
        editLoads(policy->{
            JsonObject loads=policy.has("loads")?policy.getAsJsonObject("loads"):new JsonObject();
            if(value instanceof Boolean bool)loads.addProperty(name,bool);else loads.addProperty(name,(Number)value);
            policy.add("loads",loads);
        });
    }

    private void editLoads(Consumer<JsonObject> edit){
        JsonObject config=physicsConfig(),policy=config.has("destruction")?config.getAsJsonObject("destruction"):new JsonObject();
        edit.accept(policy);DestructionProfiles.parse(policy);config.add("destruction",policy);
        context.session().edit(document->document.withExtension("phyworks",config));context.refresh();
    }

    private JsonObject physicsConfig(){
        JsonObject config=context.session().document().extensions().getAsJsonObject("phyworks");
        if(config!=null)return config.deepCopy();
        // Seed only the source-derived identity; the shared authoring panels supply all other defaults.
        config=new JsonObject();String source=context.scene().getSourceResource()==null?"model":context.scene().getSourceResource().getPath();
        String name=source.substring(source.lastIndexOf('/')+1);int dot=name.lastIndexOf('.');if(dot>0)name=name.substring(0,dot);
        name=name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_./-]+","_");
        config.addProperty("profile","phyworks:"+(name.isBlank()?"model":name));return config;
    }

    private final class Inspector implements WorkbenchExtensions.Inspector {
        private final boolean filterRuntime;
        Inspector(boolean filterRuntime){this.filterRuntime=filterRuntime;}
        @Override public WorkbenchExtensions.Context context(){return context;}
        @Override public void label(String value){if(!filterRuntime||!value.startsWith("Server performance:"))controls.add((x,y,w)->labels.add(new Label(FlatUi.clip(font,value,w),x,y+8,FlatUi.TEXT)));}
        @Override public void text(String title,String value,Consumer<String> setter){field(title,value,setter);}
        @Override public void number(String title,float value,Consumer<Float> setter){field(title,Float.toString(value),text->{float number=Float.parseFloat(text);if(!Float.isFinite(number))throw new IllegalArgumentException("Enter a finite number");setter.accept(number);});}
        @Override public void toggle(String title,BooleanSupplier value,Runnable action){controls.add((x,y,w)->addRenderableWidget(FlatUi.toggle(x,y,w,26,Component.literal(title),value,button->perform(action))));}
        @Override public void action(String title,Runnable action){
            var destination=switch(title){case "Open collision settings"->PhyWorksWorkspace.COLLISION;case "Open materials"->PhyWorksWorkspace.MATERIALS;
                case "Open ballistics"->PhyWorksWorkspace.BALLISTICS;case "Open destruction"->PhyWorksWorkspace.DESTRUCTION;default->null;};
            Runnable command=destination==null?action:()->LookDevNavigation.open(destination);
            controls.add((x,y,w)->addRenderableWidget(FlatUi.button(x,y,w,26,Component.literal(title),button->perform(command))));
        }
        @Override public void select(String title,List<String> values,String selected,Consumer<String> setter){if(!filterRuntime||!title.equals("Local impact effects"))PhyWorksWorkspaceScreen.this.select(title,values,selected,setter);}
    }

    private void field(String title,String value,Consumer<String> setter){
        controls.add((x,y,w)->{
            labels.add(new Label(FlatUi.clip(font,title,w),x,y,FlatUi.MUTED));
            EditBox field=FlatUi.field(font,x,y+16,w,26,Component.literal(title));field.setMaxLength(4096);field.setValue(value);
            field.setResponder(text->{try{setter.accept(text);status="";field.setTextColor(FlatUi.TEXT);lastEdited=field;}catch(RuntimeException failure){status=message(failure);field.setTextColor(FlatUi.ERROR);}});
            fields.put(title,field);addRenderableWidget(field);
        });
    }

    private void select(String title,List<String> values,String selected,Consumer<String> setter){
        controls.add((x,y,w)->{
            labels.add(new Label(FlatUi.clip(font,title,w),x,y,FlatUi.MUTED));
            var previous=addRenderableWidget(FlatUi.icon(x,y+16,FlatUi.Icon.PREVIOUS,Component.literal("Previous "+title),button->perform(()->setter.accept(values.get(Math.floorMod(values.indexOf(selected)-1,values.size()))))));
            var next=addRenderableWidget(FlatUi.icon(x+w-26,y+16,FlatUi.Icon.NEXT,Component.literal("Next "+title),button->perform(()->setter.accept(values.get((values.indexOf(selected)+1)%values.size())))));
            previous.active=next.active=!values.isEmpty();labels.add(new Label(FlatUi.clip(font,selected==null?"":selected,Math.max(1,w-64)),x+32,y+25,FlatUi.TEXT));
        });
    }

    private void perform(Runnable action){
        try{if(context!=null)context.session().commitTransaction();action.run();status="";rebuildWidgets();}
        catch(RuntimeException|LinkageError failure){status=message(failure);}
    }

    private void save(){
        if(context==null)return;
        try{
            context.session().commitTransaction();
            context.saveProject().whenComplete((document,error)->minecraft.execute(()->{status=error==null?"Saved":message(error);if(minecraft.screen==this)rebuildWidgets();}));
        }catch(RuntimeException|LinkageError failure){status=message(failure);}
    }

    private void openEditor(){
        LookDevNavigation.open(LookDevNavigation.EDIT);
        if(minecraft.screen instanceof ModelWorkbenchScreen editor&&editor.scene()!=null)editor.showExtension("phyworks",page.page());
    }

    @Override public void tick(){
        var current=LookDevNavigation.modelContext();
        if(!ClientPerformance.modeLabel().equals(lastMode)||context==null&&current!=null||context!=null&&(current==null||current.session()!=context.session()
                ||current.session().revision()!=revision&&getFocused()!=lastEdited)){
            String focused=fields.entrySet().stream().filter(e->e.getValue()==getFocused()).map(java.util.Map.Entry::getKey).findFirst().orElse(null);
            rebuildWidgets();if(focused!=null&&fields.containsKey(focused))setFocused(fields.get(focused));
        }
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(hasControlDown()&&key==GLFW.GLFW_KEY_S){save();return true;}
        return super.keyPressed(key,scan,modifiers);
    }
    //? if neoforge {
    /*@Override public void renderBackground(GuiGraphics graphics,int mouseX,int mouseY,float partialTick){}*///?}
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick){
        graphics.fill(0,0,width,height,FlatUi.BACKGROUND);LookDevNavigation.render(graphics,width);
        graphics.fill(0,94,width,95,FlatUi.LINE);
        for(var label:labels)graphics.drawString(font,label.text(),label.x(),label.y(),label.color(),false);
        if(!status.isEmpty())graphics.drawString(font,FlatUi.clip(font,status,Math.max(1,span-150)),left+(pages>1?150:0),height-24,FlatUi.MUTED,false);
        super.render(graphics,mouseX,mouseY,partialTick);
    }
    @Override public void removed(){if(context!=null)context.session().commitTransaction();}
    @Override public void onClose(){LookDevNavigation.close(null);}
    @Override public boolean isPauseScreen(){return false;}
    private static String message(Throwable failure){while(failure.getCause()!=null)failure=failure.getCause();return failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage();}
}
