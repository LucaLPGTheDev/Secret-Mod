package com.autoxbowcart;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import java.util.HashSet;
import java.util.Set;

public class AutoXBowCart implements ClientModInitializer {

    private static final MinecraftClient MC = MinecraftClient.getInstance();
    private static final Set<String> FRIENDS = new HashSet<>();

    private static double RANGE = 5.0;
    private static long BASE_DELAY_MS = 150;
    private static float SPEED_MULTIPLIER = 1.0f;
    private static int MAX_FAILS = 5;
    private static boolean DEBUG_MODE = false;
    private static boolean ONE_CLICK_MODE = false;
    private static boolean SAFE_MODE = false;

    private static KeyBinding toggleKey;
    private static KeyBinding oneClickKey;

    private static boolean enabled = false;
    private static long lastAttack = 0;
    private static int failCount = 0;
    private static String waitingForKey = null;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoxbowcart.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                KeyBinding.Category.MISC
        ));

        oneClickKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autoxbowcart.oneclick",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                KeyBinding.Category.MISC
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.world == null) return;

            // Смена биндов
            if (waitingForKey != null) {
                if (GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS) {
                    waitingForKey = null;
                    client.player.sendMessage(Text.literal("§cRebinding cancelled"), false);
                    MC.execute(() -> MC.setScreen(new AXCSettingsScreen()));
                    return;
                }

                for (int key = 0; key <= GLFW.GLFW_KEY_LAST; key++) {
                    if (GLFW.glfwGetKey(client.getWindow().getHandle(), key) == GLFW.GLFW_PRESS) {
                        InputUtil.Key newKey = InputUtil.Type.KEYSYM.createFromCode(key);

                        if (waitingForKey.equals("toggle")) {
                            toggleKey.setBoundKey(newKey);
                        } else if (waitingForKey.equals("oneclick")) {
                            oneClickKey.setBoundKey(newKey);
                        }

                        waitingForKey = null;
                        client.player.sendMessage(Text.literal("§aKey bound successfully"), false);
                        MC.execute(() -> MC.setScreen(new AXCSettingsScreen()));
                        break;
                    }
                }
            }

            // One-Click
            if (oneClickKey.wasPressed()) {
                if (!ONE_CLICK_MODE) {
                    sendMsg(client.player, "§cOne-Click Mode is OFF");
                } else {
                    BlockPos targetBlock = getBlockFromCrosshair(client.player);
                    if (targetBlock == null) {
                        sendMsg(client.player, "§cNo block in crosshair");
                    } else if (!isValidTarget(client.player, targetBlock)) {
                        sendMsg(client.player, "§cToo far or invalid block (max 5 blocks)");
                    } else {
                        ClientPlayerEntity p = client.player;
                        ClientWorld w = client.world;
                        new Thread(() -> executeSequence(p, w, targetBlock)).start();
                    }
                }
            }

            // Auto toggle
            if (toggleKey.wasPressed()) {
                enabled = !enabled;
                failCount = 0;
                sendMsg(client.player, enabled ? "§aENABLED" : "§cDISABLED");
            }

            // Auto mode
            if (!enabled) return;

            long cooldown = (long)(BASE_DELAY_MS / SPEED_MULTIPLIER);
            if (System.currentTimeMillis() - lastAttack < cooldown) return;

            if (failCount >= MAX_FAILS) {
                enabled = false;
                sendMsg(client.player, "§4Auto-disabled: " + MAX_FAILS + " failures");
                return;
            }

            PlayerEntity target = findNearestPlayer(client.player, client.world);
            if (target != null) {
                BlockPos railPos = calcRailPos(client.player, client.world, target);
                if (railPos != null) {
                    ClientPlayerEntity p = client.player;
                    ClientWorld w = client.world;
                    new Thread(() -> executeSequence(p, w, railPos)).start();
                }
            }
        });

        registerCommands();
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("axc")
                    .then(ClientCommandManager.literal("settings")
                            .executes(ctx -> {
                                MC.execute(() -> MC.setScreen(new AXCSettingsScreen()));
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("toggle")
                            .executes(ctx -> {
                                enabled = !enabled;
                                failCount = 0;
                                sendMsg(MC.player, enabled ? "§aENABLED" : "§cDISABLED");
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("reset")
                            .executes(ctx -> {
                                resetAllSettings();
                                sendMsg(MC.player, "§eSettings reset");
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("friends")
                            .then(ClientCommandManager.literal("add")
                                    .then(ClientCommandManager.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                            .executes(ctx -> {
                                                String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
                                                FRIENDS.add(name.toLowerCase());
                                                sendMsg(MC.player, "§aFriend added: " + name);
                                                return 1;
                                            })
                                    )
                            )
                            .then(ClientCommandManager.literal("remove")
                                    .then(ClientCommandManager.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                            .executes(ctx -> {
                                                String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
                                                FRIENDS.remove(name.toLowerCase());
                                                sendMsg(MC.player, "§cFriend removed: " + name);
                                                return 1;
                                            })
                                    )
                            )
                            .then(ClientCommandManager.literal("list")
                                    .executes(ctx -> {
                                        if (FRIENDS.isEmpty()) {
                                            sendMsg(MC.player, "§7No friends");
                                        } else {
                                            sendMsg(MC.player, "§aFriends: " + String.join(", ", FRIENDS));
                                        }
                                        return 1;
                                    })
                            )
                    )
            );
        });
    }
