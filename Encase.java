package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayList;

public class Encase extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("渲染");

    // General Settings
    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("Range")
        .description("【球形蓝图生成范围】以玩家为中心生成球形蓝图的最大半径。")
        .defaultValue(6.0)
        .min(1.0)
        .sliderMax(20.0) // 提高上限，因为现在效率很高
        .build()
    );

    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("放置延迟")
        .description("每次批量放置后的延迟 (单位: tick)。")
        .defaultValue(0)
        .min(0)
        .sliderMax(10)
        .build()
    );

    private final Setting<Integer> blocksPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("Tick")
        .description("每个游戏刻尝试放置的方块数量。")
        .defaultValue(1)
        .min(1)
        .sliderMax(5)
        .build()
    );

    private final Setting<Integer> blueprintUpdateInterval = sgGeneral.add(new IntSetting.Builder()
        .name("蓝图更新间隔")
        .description("多久重新计算一次蓝图 (单位: tick)。")
        .defaultValue(40)
        .min(1)
        .sliderMax(100)
        .build()
    );

    private final Setting<List<Block>> blocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("方块")
        .description("用于放置的方块列表。")
        .build()
    );

    private final Setting<ListMode> blockFilter = sgGeneral.add(new EnumSetting.Builder<ListMode>()
        .name("方块过滤模式")
        .description("如何使用方块列表。")
        .defaultValue(ListMode.Whitelist)
        .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("旋转")
        .description("放置时朝向目标方块。")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> swing = sgGeneral.add(new BoolSetting.Builder()
        .name("挥臂")
        .description("在客户端渲染手臂挥动。")
        .defaultValue(true)
        .build()
    );

    // Render Settings
    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("渲染蓝图")
        .description("渲染所有待建造的蓝图位置。")
        .defaultValue(true)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("形状模式")
        .description("渲染形状的模式。")
        .defaultValue(ShapeMode.Both)
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("侧面颜色")
        .description("渲染方块的侧面颜色。")
        .defaultValue(new SettingColor(255, 215, 0, 30))
        .visible(render::get)
        .build()
    );

    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("线条颜色")
        .description("渲染方块的线条颜色。")
        .defaultValue(new SettingColor(255, 215, 0, 100))
        .visible(render::get)
        .build()
    );

    private int delayTimer = 0;
    private int blueprintUpdateTimer = 0;
    private final BlockPos.Mutable blockPos = new BlockPos.Mutable();
    private final Set<BlockPos> blueprints = new HashSet<>();

    public Encase() {
        super(AddonTemplate.CATEGORY, "encase", "智能地在球形范围内扩展蓝图并自动建造。");
    }

    @Override
    public void onActivate() {
        delayTimer = 0;
        blueprintUpdateTimer = 0;
        blueprints.clear();
        updateBlueprints();
    }

    @Override
    public void onDeactivate() {
        blueprints.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        blueprintUpdateTimer++;
        if (blueprintUpdateTimer >= blueprintUpdateInterval.get()) {
            updateBlueprints();
            blueprintUpdateTimer = 0;
        }

        if (render.get()) {
            for (BlockPos pos : blueprints) {
                RenderUtils.renderTickingBlock(pos, sideColor.get(), lineColor.get(), shapeMode.get(), 0, 2, true, false);
            }
        }

        if (delayTimer > 0) {
            delayTimer--;
            return;
        }

        if (blueprints.isEmpty()) return;

        FindItemResult result = findBlock();
        if (!result.found()) {
            return;
        }

        int placedThisTick = 0;
        while (placedThisTick < blocksPerTick.get()) {


	Vec3d playerPos = Vec3d.ofCenter(mc.player.getBlockPos());


            BlockPos target = blueprints.stream()
                .min(Comparator.comparingDouble(p -> playerPos.squaredDistanceTo(Vec3d.ofCenter(p))))
                .orElse(null);

            if (target == null) break;

            if (BlockUtils.place(target, result, rotate.get(), 100, swing.get(), true)) {
                blueprints.remove(target);
                placedThisTick++;
            } else {
                break;
            }
        }

        if (placedThisTick > 0) {
            delayTimer = delay.get();
        }
    }

    /**
     * 【修复3 - 高效球形蓝图生成】
     * 使用数学公式直接遍历球体，避免检查立方体中的大量无效点，性能巨幅提升。
     */
    private void updateBlueprints() {
        blueprints.clear();
        BlockPos playerPos = mc.player.getBlockPos();
        double rangeSq = range.get() * range.get();
        int r = range.get().intValue();

        // 从下到上遍历 Y 轴
        for (int y = -r; y <= r; y++) {
            // 计算当前 Y 层的圆形半径的平方
            double rLayerSq = rangeSq - (y * y);
            if (rLayerSq < 0) continue;
            int rLayer = (int) Math.sqrt(rLayerSq);

            // 遍历当前 Y 层的 XZ 平面圆
            for (int x = -rLayer; x <= rLayer; x++) {
                for (int z = -rLayer; z <= rLayer; z++) {
                    // 检查点是否在圆内 (x^2 + z^2 <= rLayerSq)
                    if (x * x + z * z > rLayerSq) continue;

                    BlockPos centerPos = playerPos.add(x, y, z);
                    if (mc.world.getBlockState(centerPos).isAir()) continue;

                    Block blockAtCenter = mc.world.getBlockState(centerPos).getBlock();
                    if (isBlockSelected(blockAtCenter)) continue;

                    for (Direction direction : Direction.values()) {
                        blockPos.set(centerPos, direction);
                        if (mc.world.getBlockState(blockPos).isAir() && BlockUtils.canPlace(blockPos)) {
                            blueprints.add(blockPos.toImmutable());
                        }
                    }
                }
            }
        }
    }

    private boolean isBlockSelected(Block block) {
        if (blockFilter.get() == ListMode.Whitelist) {
            return blocks.get().contains(block);
        } else {
            return !blocks.get().contains(block);
        }
    }

    private FindItemResult findBlock() {
        return InvUtils.findInHotbar(this::isValidBlock);
    }
    private boolean isValidBlock(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) return false;
        Block block = blockItem.getBlock();

        if (blockFilter.get() == ListMode.Whitelist && !blocks.get().contains(block)) return false;
        if (blockFilter.get() == ListMode.Blacklist && blocks.get().contains(block)) return false;

        return true;
    }

    public enum ListMode {
        Whitelist,
        Blacklist
    }
}
