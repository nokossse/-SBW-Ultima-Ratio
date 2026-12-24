package com.nokosse.ultimaratio.command;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * /ultima config [key [value]]: reads and writes ultimaratio-common.toml in game. Every option of the spec is listed
 * automatically. All of them are read at the time of use, so a change applies at once, without /reload.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID)
public final class UltimaCommand {
    private UltimaCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> config = Commands.literal("config").executes(c -> {
            UltimaRatioConfig.SPEC.getValues().valueMap().keySet().stream().sorted()
                    .forEach(key -> show(c.getSource(), key));
            return 1;
        });
        for (String key : UltimaRatioConfig.SPEC.getValues().valueMap().keySet()) {
            // the default tells the type: the file is not necessarily loaded yet when commands are registered
            ForgeConfigSpec.ValueSpec spec = UltimaRatioConfig.SPEC.getSpec().get(key);
            Object def = spec.getDefault();
            ArgumentType<?> type = def instanceof Boolean ? BoolArgumentType.bool()
                    : def instanceof Integer ? IntegerArgumentType.integer()
                    : DoubleArgumentType.doubleArg();
            config.then(Commands.literal(key)
                    .executes(c -> {
                        show(c.getSource(), key);
                        return 1;
                    })
                    .then(Commands.argument("value", type)
                            .executes(c -> set(c.getSource(), key, c.getArgument("value", def.getClass())))));
        }
        event.getDispatcher().register(Commands.literal("ultima")
                .requires(source -> source.hasPermission(2))
                .then(config));
    }

    private static void show(CommandSourceStack source, String key) {
        ForgeConfigSpec.ConfigValue<?> value = UltimaRatioConfig.SPEC.getValues().get(key);
        source.sendSuccess(() -> Component.literal(key + " = " + value.get()), false);
    }

    private static int set(CommandSourceStack source, String key, Object newValue) {
        ForgeConfigSpec.ValueSpec spec = UltimaRatioConfig.SPEC.getSpec().get(key);
        if (!spec.test(newValue)) {
            source.sendFailure(Component.translatable("commands.ultimaratio.config.out_of_range", key, String.valueOf(newValue)));
            return 0;
        }
        ForgeConfigSpec.ConfigValue<Object> value = UltimaRatioConfig.SPEC.getValues().get(key);
        value.set(newValue);
        value.save();
        source.sendSuccess(() -> Component.translatable("commands.ultimaratio.config.set", key, String.valueOf(newValue)), true);
        // the config is not synced: on a dedicated server, what the player's game reads stays in the player's own file
        if (source.getServer().isDedicatedServer()
                && (key.equals("airToAirNoGroundLock") || key.equals("samptMinTargetHeight") || key.endsWith("Range"))) {
            source.sendSuccess(() -> Component.translatable("commands.ultimaratio.config.client_side"), false);
        }
        return 1;
    }
}
