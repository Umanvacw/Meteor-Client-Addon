package com.yiyi.addon.modules;

import com.yiyi.addon.Addon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.*;
import net.minecraft.item.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.*;

public class AutoSapling extends Module {
    private final Setting<Double> range = settings.getDefaultGroup().add(new DoubleSetting.Builder().name("range").defaultValue(6.0).build());
    private final Setting<Integer> delay = settings.getDefaultGroup().add(new IntSetting.Builder().name("delay").defaultValue(50).build());
    private final Setting<Integer> spacing = settings.getDefaultGroup().add(new IntSetting.Builder().name("spacing").defaultValue(2).build());
    private final Setting<Boolean> rotate = settings.getDefaultGroup().add(new BoolSetting.Builder().name("rotate").defaultValue(true).build());
    private final Setting<Boolean> placeDirt = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("place-dirt").description("开启后，树苗只能放置在模块自动放置的泥土上").defaultValue(false).build());
    private final Setting<Boolean> instant = settings.getDefaultGroup().add(new BoolSetting.Builder()
            .name("instant").description("同tick内放置泥土和树苗（关闭可避免被反作弊检测）").defaultValue(true).build());
    private final Setting<Boolean> render = settings.getDefaultGroup().add(new BoolSetting.Builder().name("render").defaultValue(true).build());
    private final Setting<SettingColor> color = settings.getDefaultGroup().add(new ColorSetting.Builder()
            .name("color").defaultValue(new SettingColor(76, 175, 80, 100)).visible(render::get).build());

    private final Set<BlockPos> processed = new HashSet<>(), placedDirts = new HashSet<>();
    private final Set<Block> grounds = Set.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.ROOTED_DIRT, Blocks.MOSS_BLOCK);
    private BlockPos target;
    private long lastTime;

    public AutoSapling() {
        super(Addon.CATEGORY, "auto-sapling", "自动种植树苗");
    }

    @Override
    public void onActivate() {
        reset();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || System.currentTimeMillis() - lastTime < delay.get()) return;

        // 实时清理过期记忆
        processed.removeIf(pos -> mc.world.getBlockState(pos).isAir());
        if (placeDirt.get()) placedDirts.removeIf(pos -> mc.world.getBlockState(pos).getBlock() != Blocks.DIRT);

        var sapling = InvUtils.findInHotbar(stack -> stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof SaplingBlock);
        if (!sapling.found()) return;

        Vec3d playerVec = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        double rangeSq = range.get() * range.get();

        // 找到离玩家最近的坑位（不分泥土和树苗，只找距离最近的合法坑）
        BlockPos closestTarget = findClosest(playerVec, rangeSq);
        if (closestTarget == null) return;

        target = closestTarget;
        BlockPos downPos = closestTarget.down();

        // 第一步：如果底下是空气，先垫泥
        if (placeDirt.get() && mc.world.getBlockState(downPos).isAir()) {
            var dirt = InvUtils.findInHotbar(Items.DIRT);
            if (dirt.found()) {
                if (BlockUtils.place(downPos, dirt, rotate.get(), 0)) {
                    placedDirts.add(downPos);
                    lastTime = System.currentTimeMillis();
                    if (!instant.get()) return; // 如果关闭了instant，垫完泥直接等下个tick来种树
                }
            } else {
                return; // 如果需要铺泥但是没有泥了，直接放弃这个点
            }
        }

        // 第二步：只要底下有泥土/草地，直接种树苗
        if (grounds.contains(mc.world.getBlockState(downPos).getBlock()) || placedDirts.contains(downPos)) {
            if (BlockUtils.place(closestTarget, sapling, rotate.get(), 0)) {
                processed.add(closestTarget);
                lastTime = System.currentTimeMillis();
            }
        }
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (!render.get() || target == null) return;
        event.renderer.box(target, color.get(), color.get(), ShapeMode.Both, 0);
    }

    private BlockPos findClosest(Vec3d playerVec, double rangeSq) {
        BlockPos closest = null;
        double minDist = Double.MAX_VALUE;

        int sp = Math.max(1, spacing.get());
        int startX = (int) (Math.floor((playerVec.x - range.get()) / (double) sp) * sp);
        int startZ = (int) (Math.floor((playerVec.z - range.get()) / (double) sp) * sp);
        int endX = (int) (playerVec.x + range.get());
        int endZ = (int) (playerVec.z + range.get());

        for (int x = startX; x <= endX; x += sp) {
            for (int z = startZ; z <= endZ; z += sp) {
                // 【修改这里】：把 -2 到 +2 改成和 range 同步
                for (int y = (int) (playerVec.y - range.get()); y <= playerVec.y + range.get(); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    // 下面的这句会自动把超出球体范围的坐标剔除掉，形成完美的球形
                    if (playerVec.squaredDistanceTo(Vec3d.ofCenter(pos)) > rangeSq) continue; 
                    if (!canPlace(pos) || !checkNeighbors(pos)) continue;

                    double dist = playerVec.squaredDistanceTo(Vec3d.ofCenter(pos));
                    if (dist < minDist) {
                        minDist = dist;
                        closest = pos;
                    }
                }
            }
        }
        return closest;
    }


    private boolean checkNeighbors(BlockPos pos) {
        int sp = spacing.get();
        double minDistSq = (sp - 0.5) * (sp - 0.5);
        for (BlockPos done : processed) if (pos.getSquaredDistance(done) < minDistSq) return false;
        int checkRange = Math.max(1, sp);
        for (int x = -checkRange; x <= checkRange; x++) {
            for (int z = -checkRange; z <= checkRange; z++) {
                if (x == 0 && z == 0) continue;
                if ((x * x + z * z) >= sp * sp) continue;
                if (mc.world.getBlockState(pos.add(x, 0, z)).getBlock() instanceof SaplingBlock) return false;
            }
        }
        return true;
    }

    private boolean canPlace(BlockPos pos) {
        if (!mc.world.getBlockState(pos).isAir() || !mc.world.getBlockState(pos.up()).isAir()) return false;
        if (placeDirt.get()) {
            BlockPos downPos = pos.down();
            if (placedDirts.contains(downPos)) return true;
            if (mc.world.getBlockState(downPos.down()).getBlock() instanceof SaplingBlock) return false;
            return mc.world.getBlockState(downPos).isAir() && !mc.world.getBlockState(downPos.down()).isAir() && !placedDirts.contains(downPos.down());
        }
        return grounds.contains(mc.world.getBlockState(pos.down()).getBlock());
    }

    private void reset() {
        processed.clear();
        placedDirts.clear();
        target = null;
        lastTime = 0;
    }

    @Override
    public String getInfoString() {
        return String.valueOf(processed.size());
    }
}
