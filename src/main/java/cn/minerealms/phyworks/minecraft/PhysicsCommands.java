package cn.minerealms.phyworks.minecraft;

import cn.minerealms.phyworks.PhyWorks;
import cn.minerealms.phyworks.api.Vector3;
import cn.minerealms.phyworks.core.NativeSmoke;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Locale;

final class PhysicsCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("phyworks").requires(source -> source.hasPermission(2))
                .then(Commands.literal("status").executes(context -> run(context.getSource(), () -> ServerPhysics.status())))
                .then(Commands.literal("performance").executes(context->run(context.getSource(),()->"PhyWorks performance="+ServerPhysics.performance()))
                        .then(Commands.literal("NORMAL").executes(context->run(context.getSource(),()->ServerPhysics.performance(cn.minerealms.phyworks.api.PerformanceMode.NORMAL))))
                        .then(Commands.literal("ULTRA").executes(context->run(context.getSource(),()->ServerPhysics.performance(cn.minerealms.phyworks.api.PerformanceMode.ULTRA)))))
                .then(Commands.literal("models").executes(context -> run(context.getSource(), () ->
                        ServerPhysics.models(context.getSource().getLevel()))))
                .then(Commands.literal("ballistics").executes(context -> run(context.getSource(), () ->
                        cn.minerealms.phyworks.compat.tacz.TaczPhysicsBridge.status())))
                .then(Commands.literal("test")
                        .then(Commands.literal("replication").requires(source->ReplicationSmoke.enabled()).executes(context->run(context.getSource(),()->{
                            ReplicationSmoke.start(context.getSource().getServer().overworld());
                            return "PhyWorks replication verification restarted";
                        })))
                        .executes(context -> run(context.getSource(), () -> {
                    if (!ServerPhysics.available()) throw new IllegalStateException(ServerPhysics.status());
                    var result = NativeSmoke.run();
                    PhyWorks.LOGGER.info("Native smoke requested: {}", result);
                    return String.format(Locale.ROOT, "PhysX PASS: rest=%.3fm, impulseVelocity=%.3fm/s, steps=%d, time=%.2fms",
                            result.restHeight(), result.upwardVelocity(), result.steps(), result.nanos() / 1_000_000.0);
                })))
                .then(Commands.literal("debug").then(Commands.argument("enabled", BoolArgumentType.bool()).executes(context ->
                        run(context.getSource(), () -> {
                            boolean enabled = BoolArgumentType.getBool(context, "enabled");
                            ServerPhysics.debug(enabled);
                            return "PhyWorks debug=" + enabled;
                        }))))
                .then(Commands.literal("demo").executes(context -> run(context.getSource(), () -> {
                    var player = context.getSource().getPlayerOrException();
                    return DebugDemo.spawn(player);
                })))
                .then(Commands.literal("clear").executes(context -> run(context.getSource(), () -> {
                    var level = context.getSource().getLevel();
                    DebugDemo.clear(level, ServerPhysics.world(level));
                    return "PhyWorks demo bodies cleared";
                })))
                .then(Commands.literal("ray")
                        .then(Commands.literal("trace").then(Commands.argument("enabled",BoolArgumentType.bool()).executes(context->run(context.getSource(),()->BallisticDebug.trace(context.getSource().getPlayerOrException(),BoolArgumentType.getBool(context,"enabled"))))))
                        .then(Commands.literal("history").executes(context->run(context.getSource(),()->BallisticDebug.history(context.getSource().getPlayerOrException()))))
                        .then(Commands.literal("clear").executes(context->run(context.getSource(),()->BallisticDebug.clear(context.getSource().getPlayerOrException()))))
                        .then(Commands.literal("predict").then(Commands.argument("ammo",net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .then(Commands.argument("speed_mps",com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(.1,5000))
                                        .then(Commands.argument("range_m",com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(.1,256))
                                                .executes(context->run(context.getSource(),()->BallisticDebug.predict(context.getSource().getPlayerOrException(),
                                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(context,"ammo").toString(),
                                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(context,"speed_mps"),
                                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(context,"range_m"))))))))
                        .executes(context -> run(context.getSource(), () -> {
                    var player = context.getSource().getPlayerOrException();
                    var eye = player.getEyePosition();
                    var end = eye.add(player.getLookAngle().scale(16));
                    return (net.minecraftforge.fml.ModList.get().isLoaded("assimploader")?
                            cn.minerealms.phyworks.compat.assimploader.AssimpCollisionBridge.raycast(player.serverLevel(),new Vector3(eye.x,eye.y,eye.z),new Vector3(end.x,end.y,end.z)):
                            ServerPhysics.world(player.serverLevel()).raycast(new Vector3(eye.x, eye.y, eye.z),new Vector3(end.x, end.y, end.z)))
                            .map(hit -> String.format(Locale.ROOT, "Hit body=%d source=%s part=%s material=%s hardness=%.1fMPa distance=%.3fm",
                                    hit.body().sequence(), ServerPhysics.source(player.serverLevel(), hit.body()),
                                    hit.part(), hit.materialId(), hit.material().hardnessMPa(), hit.distance())).orElse("No physics hit");
                }))));
    }

    @FunctionalInterface private interface Action { String run() throws Exception; }
    private static int run(CommandSourceStack source, Action action) {
        try {
            String result = action.run();
            source.sendSuccess(() -> Component.literal(result), false);
            return 1;
        } catch (Exception | LinkageError e) {
            PhyWorks.LOGGER.error("Physics command failed in {} at {}", source.getLevel().dimension().location(), source.getPosition(), e);
            source.sendFailure(Component.literal("PhyWorks: " + e.getMessage()));
            return 0;
        }
    }
    private PhysicsCommands() { }
}
