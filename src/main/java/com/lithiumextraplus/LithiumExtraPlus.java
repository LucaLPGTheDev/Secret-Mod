package com.lithiumextraplus;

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

public class LithiumExtraPlus implements ClientModInitializer {

    private static final MinecraftClient MC = MinecraftClient.getInstance();
    private static final Set<String> FRIENDS = new HashSet<>();

    private static double RANGE = 5.0;
    private static long BASE_DELAY_MS = 300;
    private static float SPEED_MULTIPLIER = 1.0f;
    private static int MAX_FAILS = 5;
    private static boolean DEBUG_MODE = false;
    private static boolean ONE_CLICK_MODE = false;
    private static boolean SAFE_MODE = false;

    private static KeyBinding toggleKey;
    private static KeyBinding oneClickKey;
    private static KeyBinding manualSelectKey;
    private static boolean nextManualSelectFlint = false;

    private static boolean enabled = false;
    private static long lastAttack = 0;
    private static int failCount = 0;
    private static String waitingForKey = null;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lithiumextra.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                KeyBinding.Category.MISC
        ));

        oneClickKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lithiumextra.oneclick",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                KeyBinding.Category.MISC
        ));

        manualSelectKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.lithiumextra.manual_select",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                KeyBinding.Category.MISC
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Keep the toggle key responsive even when no world is loaded.
            if (toggleKey.wasPressed()) {
                enabled = !enabled;
                failCount = 0;
            }

            if (client.player == null || client.world == null) return;

            // Manual item selection only: R alternates between a rail and Flint and Steel.
            // It does not place blocks, interact, or trigger the automated sequence.
            if (manualSelectKey.wasPressed()) {
                boolean selected;
                if (!nextManualSelectFlint) {
                    selected = swapToItemHotbar(client.player, Items.RAIL)
                            || swapToItemHotbar(client.player, Items.POWERED_RAIL);
                    if (selected) {
                        nextManualSelectFlint = true;
                        client.player.sendMessage(Text.literal("Selected rail."), true);
                    } else {
                        client.player.sendMessage(Text.literal("No rail in hotbar."), true);
                    }
                } else {
                    selected = swapToItemHotbar(client.player, Items.FLINT_AND_STEEL);
                    if (selected) {
                        nextManualSelectFlint = false;
                        client.player.sendMessage(Text.literal("Selected Flint and Steel."), true);
                    } else {
                        client.player.sendMessage(Text.literal("No Flint and Steel in hotbar."), true);
                    }
                }
            }

            // Rebinding
            if (waitingForKey != null) {
                if (GLFW.glfwGetKey(client.getWindow().getHandle(), GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS) {
                    waitingForKey = null;
                    MC.execute(() -> MC.setScreen(new LithiumExtraSettingsScreen()));
                    return;
                }

                for (int key = 0; key <= GLFW.GLFW_KEY_LAST; key++) {
                    if (GLFW.glfwGetKey(client.getWindow().getHandle(), key) == GLFW.GLFW_PRESS) {
                        InputUtil.Key newKey = InputUtil.Type.KEYSYM.createFromCode(key);

                        if (waitingForKey.equals("toggle")) {
                            toggleKey.setBoundKey(newKey);
                        } else if (waitingForKey.equals("oneclick")) {
                            oneClickKey.setBoundKey(newKey);
                        } else if (waitingForKey.equals("manualselect")) {
                            manualSelectKey.setBoundKey(newKey);
                        }

                        waitingForKey = null;
                        MC.execute(() -> MC.setScreen(new LithiumExtraSettingsScreen()));
                        break;
                    }
                }
            }

            // One-Click
            if (oneClickKey.wasPressed()) {
                if (ONE_CLICK_MODE) {
                    BlockPos targetBlock = getBlockFromCrosshair(client.player);
                    if (targetBlock != null && isValidTarget(client.player, targetBlock)) {
                        ClientPlayerEntity p = client.player;
                        ClientWorld w = client.world;
                        new Thread(() -> executeSequence(p, w, targetBlock)).start();
                    }
                }
            }

            // Auto mode
            if (!enabled) return;

            long cooldown = (long)(BASE_DELAY_MS / SPEED_MULTIPLIER);
            if (System.currentTimeMillis() - lastAttack < cooldown) return;

            if (failCount >= MAX_FAILS) {
                enabled = false;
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
            dispatcher.register(ClientCommandManager.literal("lithiumextra")
                    .then(ClientCommandManager.literal("settings")
                            .executes(ctx -> {
                                MC.execute(() -> MC.setScreen(new LithiumExtraSettingsScreen()));
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("toggle")
                            .executes(ctx -> {
                                enabled = !enabled;
                                failCount = 0;
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("reset")
                            .executes(ctx -> {
                                resetAllSettings();
                                return 1;
                            })
                    )
                    .then(ClientCommandManager.literal("friends")
                            .then(ClientCommandManager.literal("add")
                                    .then(ClientCommandManager.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                            .executes(ctx -> {
                                                String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
                                                FRIENDS.add(name.toLowerCase());
                                                return 1;
                                            })
                                    )
                            )
                            .then(ClientCommandManager.literal("remove")
                                    .then(ClientCommandManager.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                            .executes(ctx -> {
                                                String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
                                                FRIENDS.remove(name.toLowerCase());
                                                return 1;
                                            })
                                    )
                            )
                            .then(ClientCommandManager.literal("list")
                                    .executes(ctx -> {
                                        // silent
                                        return 1;
                                    })
                            )
                    )
            );

            // Backwards-compatible command alias for existing /axc usage.
            dispatcher.register(ClientCommandManager.literal("axc")
                    .redirect(dispatcher.getRoot().getChild("lithiumextra")));
        });
    }

    private boolean isValidTarget(ClientPlayerEntity p, BlockPos targetBlock) {
        if (MC.world == null) return false;

        Vec3d playerPos = Vec3d.ofCenter(p.getBlockPos());
        Vec3d targetPos = Vec3d.ofCenter(targetBlock);
        double dist = playerPos.distanceTo(targetPos);

        if (dist > 5.0) return false;

        BlockPos below = targetBlock.down();
        if (!MC.world.getBlockState(below).isSolidBlock(MC.world, below)) return false;

        if (!MC.world.getBlockState(targetBlock).isAir()) return false;

        return true;
    }

    private void executeSequence(ClientPlayerEntity p, ClientWorld w, BlockPos railPos) {
        if (p == null || w == null || railPos == null) return;

        try {
            int crossbowSlot = findChargedCrossbow(p);
            if (crossbowSlot == -1) return;
            if (!hasRail(p)) return;
            if (!hasItem(p, Items.TNT_MINECART)) return;
            if (!hasItem(p, Items.FLINT_AND_STEEL)) return;
            if (SAFE_MODE && !hasItem(p, Items.OAK_SLAB)) return;

            BlockPos firePos = calcFirePos(p, railPos);
            if (firePos == null) return;

            // 1. Rail
            MC.execute(() -> {
                swapToItemHotbar(p, Items.RAIL);
                if (!hasItem(p, Items.RAIL)) swapToItemHotbar(p, Items.POWERED_RAIL);
                rotateAndSendPacket(p, railPos);
                clickOnBlockBelow(p, railPos);
            });
            // Keep the selected rail visible in hand before switching to the minecart.
            sleep(300);

            // 2. Minecart
            MC.execute(() -> {
                swapToItemHotbar(p, Items.TNT_MINECART);
                rotateAndSendPacket(p, railPos);
                clickOnBlock(p, railPos);
            });
            // Keep the minecart visibly selected before continuing.
            sleep(300);

            // 3. Fire
            MC.execute(() -> {
                swapToItemHotbar(p, Items.FLINT_AND_STEEL);
                rotateAndSendPacket(p, firePos);
                clickOnBlockBelow(p, firePos);
            });

            // 4. Safe Mode
            if (SAFE_MODE) {
                BlockPos safePos = calcSafePos(p, firePos);
                if (safePos != null) {
                    MC.execute(() -> {
                        swapToItemHotbar(p, Items.OAK_SLAB);
                        rotateAndSendPacket(p, safePos);
                        clickOnBlockBelow(p, safePos);
                    });
                }
            }

            // 5. Shoot
            MC.execute(() -> {
                p.getInventory().setSelectedSlot(crossbowSlot);
                if (MC.getNetworkHandler() != null) {
                    MC.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(crossbowSlot));
                }
                rotateAndSendPacket(p, railPos);
                MC.options.useKey.setPressed(true);
            });

            sleep(100);

            MC.execute(() -> {
                if (MC.getNetworkHandler() != null) {
                    MC.getNetworkHandler().sendPacket(
                            new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, 0, p.getYaw(), p.getPitch())
                    );
                }
                MC.options.useKey.setPressed(false);
                p.swingHand(Hand.MAIN_HAND);
            });

            lastAttack = System.currentTimeMillis();
            failCount = 0;
        } catch (Exception e) {
            failCount++;
            lastAttack = System.currentTimeMillis();
        }
    }

    private void clickOnBlock(ClientPlayerEntity p, BlockPos pos) {
        ClientPlayerInteractionManager im = MC.interactionManager;
        if (im == null) return;
        BlockHitResult hit = new BlockHitResult(
                Vec3d.ofCenter(pos).add(0, 0.5, 0), Direction.UP, pos, false
        );
        im.interactBlock(p, Hand.MAIN_HAND, hit);
        p.swingHand(Hand.MAIN_HAND);
    }

    private void clickOnBlockBelow(ClientPlayerEntity p, BlockPos pos) {
        ClientPlayerInteractionManager im = MC.interactionManager;
        if (im == null) return;
        BlockPos below = pos.down();
        BlockHitResult hit = new BlockHitResult(
                Vec3d.ofCenter(below).add(0, 0.5, 0), Direction.UP, below, false
        );
        im.interactBlock(p, Hand.MAIN_HAND, hit);
        p.swingHand(Hand.MAIN_HAND);
    }

    private boolean swapToItemHotbar(ClientPlayerEntity p, Item item) {
        if (p == null || item == null) return false;
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getStack(i).getItem() == item) {
                p.getInventory().setSelectedSlot(i);
                if (MC.getNetworkHandler() != null) {
                    MC.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(i));
                }
                return true;
            }
        }
        return false;
    }

    private void rotateAndSendPacket(ClientPlayerEntity p, BlockPos pos) {
        if (p == null || pos == null) return;

        Vec3d target = Vec3d.ofCenter(pos);
        Vec3d eye = p.getCameraPosVec(1.0f);
        Vec3d dir = target.subtract(eye).normalize();

        double yaw = Math.toDegrees(Math.atan2(-dir.x, dir.z));
        double pitch = MathHelper.clamp(Math.toDegrees(-Math.asin(dir.y)), -90.0, 90.0);

        p.setYaw((float) yaw);
        p.setPitch((float) pitch);

        if (MC.getNetworkHandler() != null) {
            MC.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
                    p.getX(), p.getY(), p.getZ(), (float) yaw, (float) pitch,
                    p.isOnGround(), p.horizontalCollision
            ));
        }
    }

    private BlockPos calcRailPos(ClientPlayerEntity p, ClientWorld w, PlayerEntity target) {
        Vec3d pPos = Vec3d.ofCenter(p.getBlockPos());
        Vec3d tPos = Vec3d.ofCenter(target.getBlockPos());
        Vec3d dir = tPos.subtract(pPos).normalize();

        BlockPos targetBlock = target.getBlockPos();
        BlockPos railBlock;

        if (Math.abs(dir.x) > Math.abs(dir.z)) {
            railBlock = targetBlock.offset(dir.x > 0 ? Direction.WEST : Direction.EAST);
        } else {
            railBlock = targetBlock.offset(dir.z > 0 ? Direction.NORTH : Direction.SOUTH);
        }

        if (!w.getBlockState(railBlock.down()).isSolidBlock(w, railBlock.down())) return null;
        if (!w.getBlockState(railBlock).isAir()) return null;

        return railBlock;
    }

    private BlockPos calcFirePos(ClientPlayerEntity p, BlockPos railPos) {
        Vec3d pPos = Vec3d.ofCenter(p.getBlockPos());
        Vec3d rPos = Vec3d.ofCenter(railPos);
        Vec3d dir = rPos.subtract(pPos).normalize();

        BlockPos fire;
        if (Math.abs(dir.x) > Math.abs(dir.z)) {
            fire = railPos.offset(dir.x > 0 ? Direction.WEST : Direction.EAST);
        } else {
            fire = railPos.offset(dir.z > 0 ? Direction.NORTH : Direction.SOUTH);
        }

        if (MC.world == null || !MC.world.getBlockState(fire).isAir()) return null;
        return fire;
    }

    private BlockPos calcSafePos(ClientPlayerEntity p, BlockPos firePos) {
        Vec3d pPos = Vec3d.ofCenter(p.getBlockPos());
        Vec3d fPos = Vec3d.ofCenter(firePos);
        Vec3d dir = pPos.subtract(fPos).normalize();

        BlockPos safe;
        if (Math.abs(dir.x) > Math.abs(dir.z)) {
            safe = firePos.offset(dir.x > 0 ? Direction.EAST : Direction.WEST);
        } else {
            safe = firePos.offset(dir.z > 0 ? Direction.SOUTH : Direction.NORTH);
        }

        safe = new BlockPos(safe.getX(), p.getBlockPos().getY(), safe.getZ());

        if (MC.world == null || !MC.world.getBlockState(safe).isAir()) return null;
        return safe;
    }

    private BlockPos getBlockFromCrosshair(ClientPlayerEntity p) {
        if (MC.crosshairTarget instanceof BlockHitResult hit) {
            return hit.getBlockPos().up();
        }
        return null;
    }

    private PlayerEntity findNearestPlayer(ClientPlayerEntity p, ClientWorld w) {
        PlayerEntity best = null;
        double bestDist = Double.MAX_VALUE;

        for (PlayerEntity player : w.getPlayers()) {
            if (player != p && !player.isSpectator()) {
                if (FRIENDS.contains(player.getName().getString().toLowerCase())) continue;

                double d = p.squaredDistanceTo(player);
                if (d < RANGE * RANGE && d < bestDist) {
                    bestDist = d;
                    best = player;
                }
            }
        }
        return best;
    }

    private int findChargedCrossbow(ClientPlayerEntity p) {
        for (int i = 0; i < 36; i++) {
            if (p.getInventory().getStack(i).getItem() == Items.CROSSBOW &&
                    net.minecraft.item.CrossbowItem.isCharged(p.getInventory().getStack(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean hasItem(ClientPlayerEntity p, Item item) {
        for (int i = 0; i < 36; i++) {
            if (p.getInventory().getStack(i).getItem() == item) return true;
        }
        return false;
    }

    private boolean hasRail(ClientPlayerEntity p) {
        return hasItem(p, Items.RAIL) || hasItem(p, Items.POWERED_RAIL);
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private static void resetAllSettings() {
        RANGE = 5.0;
        BASE_DELAY_MS = 300;
        SPEED_MULTIPLIER = 1.0f;
        MAX_FAILS = 5;
        DEBUG_MODE = false;
        ONE_CLICK_MODE = false;
        SAFE_MODE = false;
    }

    public static class LithiumExtraSettingsScreen extends Screen {
        public LithiumExtraSettingsScreen() {
            super(Text.literal("LithiumExtraPlus Settings"));
        }

        @Override
        protected void init() {
            int cx = this.width / 2;
            int y = 30;

            this.addDrawableChild(new SliderWidget(cx - 100, y, 200, 20,
                    Text.literal("Range: " + String.format("%.1f", RANGE)),
                    RANGE / 10.0) {
                @Override
                protected void updateMessage() {
                    RANGE = Math.round(this.value * 100) / 10.0;
                    this.setMessage(Text.literal("Range: " + String.format("%.1f", RANGE)));
                }
                @Override
                protected void applyValue() {}
            });
            y += 25;

            this.addDrawableChild(new SliderWidget(cx - 100, y, 200, 20,
                    Text.literal("Speed: " + String.format("%.1fx", SPEED_MULTIPLIER)),
                    (SPEED_MULTIPLIER - 1.0) / 19.0) {
                @Override
                protected void updateMessage() {
                    SPEED_MULTIPLIER = Math.round((1.0 + this.value * 19.0) * 10) / 10f;
                    this.setMessage(Text.literal("Speed: " + String.format("%.1fx", SPEED_MULTIPLIER)));
                }
                @Override
                protected void applyValue() {}
            });
            y += 25;

            this.addDrawableChild(new SliderWidget(cx - 100, y, 200, 20,
                    Text.literal("Max Fails: " + MAX_FAILS),
                    MAX_FAILS / 20.0) {
                @Override
                protected void updateMessage() {
                    MAX_FAILS = Math.max(1, (int)(this.value * 20));
                    this.setMessage(Text.literal("Max Fails: " + MAX_FAILS));
                }
                @Override
                protected void applyValue() {}
            });
            y += 35;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("One-Click Mode: " + (ONE_CLICK_MODE ? "§aON" : "§cOFF")),
                    btn -> {
                        ONE_CLICK_MODE = !ONE_CLICK_MODE;
                        btn.setMessage(Text.literal("One-Click Mode: " + (ONE_CLICK_MODE ? "§aON" : "§cOFF")));
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 25;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("Safe Mode: " + (SAFE_MODE ? "§aON" : "§cOFF")),
                    btn -> {
                        SAFE_MODE = !SAFE_MODE;
                        btn.setMessage(Text.literal("Safe Mode: " + (SAFE_MODE ? "§aON" : "§cOFF")));
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 35;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("Toggle Key: " + toggleKey.getBoundKeyLocalizedText().getString()),
                    btn -> {
                        waitingForKey = "toggle";
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 25;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("One-Click Key: " + oneClickKey.getBoundKeyLocalizedText().getString()),
                    btn -> {
                        waitingForKey = "oneclick";
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 25;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("Manual Select Key: " + manualSelectKey.getBoundKeyLocalizedText().getString()),
                    btn -> {
                        waitingForKey = "manualselect";
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 35;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("Debug Mode: " + (DEBUG_MODE ? "§aON" : "§cOFF")),
                    btn -> {
                        DEBUG_MODE = !DEBUG_MODE;
                        btn.setMessage(Text.literal("Debug Mode: " + (DEBUG_MODE ? "§aON" : "§cOFF")));
                    }
            ).dimensions(cx - 100, y, 200, 20).build());
            y += 35;

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("§cReset Settings"),
                    btn -> {
                        resetAllSettings();
                        MC.setScreen(new LithiumExtraSettingsScreen());
                    }
            ).dimensions(cx - 100, y, 95, 20).build());

            this.addDrawableChild(ButtonWidget.builder(
                    Text.literal("§aDone"),
                    btn -> this.close()
            ).dimensions(cx + 5, y, 95, 20).build());
        }
    }
}
