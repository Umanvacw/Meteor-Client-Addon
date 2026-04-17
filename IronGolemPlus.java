package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.misc.Pool;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.PlayerUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockIterator;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.SnowGolemEntity;
import net.minecraft.entity.boss.WitherEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.util.*;

public class IronGolemPlus extends Module {
    private static final double PLAYER_ENTITY_SEARCH_RANGE = 6.0;

    public enum BuildTarget {
        IRON_GOLEM("Iron Golem", Items.IRON_BLOCK, Items.CARVED_PUMPKIN, IronGolemEntity.class, new GolemStep(0, 0, 0, Items.IRON_BLOCK), new GolemStep(0, 1, 0, Items.IRON_BLOCK), new GolemStep(-1, 1, 0, Items.IRON_BLOCK), new GolemStep(1, 1, 0, Items.IRON_BLOCK), new GolemStep(0, 2, 0, Items.CARVED_PUMPKIN)),
        WITHER("Wither", Items.SOUL_SAND, Items.WITHER_SKELETON_SKULL, WitherEntity.class, new GolemStep(0, 0, 0, Items.SOUL_SAND), new GolemStep(0, 1, 0, Items.SOUL_SAND), new GolemStep(-1, 1, 0, Items.SOUL_SAND), new GolemStep(1, 1, 0, Items.SOUL_SAND), new GolemStep(0, 2, 0, Items.WITHER_SKELETON_SKULL), new GolemStep(-1, 2, 0, Items.WITHER_SKELETON_SKULL), new GolemStep(1, 2, 0, Items.WITHER_SKELETON_SKULL)),
        SNOW_GOLEM("Snow Golem", Items.SNOW_BLOCK, Items.CARVED_PUMPKIN, SnowGolemEntity.class, new GolemStep(0, 0, 0, Items.SNOW_BLOCK), new GolemStep(0, 1, 0, Items.SNOW_BLOCK), new GolemStep(0, 2, 0, Items.CARVED_PUMPKIN));

        public final String name;
        public final Item bodyItem, headItem;
        public final Class<? extends Entity> targetClass;
        public final List<GolemStep> steps;
        BuildTarget(String name, Item body, Item head, Class<? extends Entity> clazz, GolemStep... steps) { this.name = name; this.bodyItem = body; this.headItem = head; this.targetClass = clazz; this.steps = Arrays.asList(steps); }
        @Override public String toString() { return name; }
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup(), sgRender = settings.createGroup("Render"), sgSchematic = settings.createGroup("Schematic"), sgDetection = settings.createGroup("Detection");
    
    private final Setting<BuildTarget> buildTarget = sgGeneral.add(new EnumSetting.Builder<BuildTarget>().name("build-target").defaultValue(BuildTarget.IRON_GOLEM).build());
    private final Setting<Integer> horizontalRadius = sgGeneral.add(new IntSetting.Builder().name("horizontal-radius").defaultValue(4).min(0).sliderMax(6).build());
    private final Setting<Integer> verticalRadius = sgGeneral.add(new IntSetting.Builder().name("vertical-radius").defaultValue(3).min(0).sliderMax(6).build());
    private final Setting<Priority> priority = sgGeneral.add(new EnumSetting.Builder<Priority>().name("priority").defaultValue(Priority.Closest).build());
    // 延迟改为最小值0，默认0
    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder().name("place-delay").description("Ticks between placements (0 = max speed)").defaultValue(0).min(0).sliderMax(5).build());
    private final Setting<Boolean> lockOrientationOnActivate = sgGeneral.add(new BoolSetting.Builder().name("lock-orientation-on-activate").defaultValue(false).build());

    private final Setting<Boolean> avoidPlayers = sgDetection.add(new BoolSetting.Builder().name("avoid-players").defaultValue(true).build());

    private final Setting<Boolean> enableSchematic = sgSchematic.add(new BoolSetting.Builder().name("enable-schematic").defaultValue(false).build());
    private final Setting<BlueprintPosition> blueprintPosition = sgSchematic.add(new EnumSetting.Builder<BlueprintPosition>().name("blueprint-position").defaultValue(BlueprintPosition.PlayerLevel).visible(enableSchematic::get).build());
    private final Setting<Integer> arraySize = sgSchematic.add(new IntSetting.Builder().name("array-size").defaultValue(3).min(1).sliderMax(10).visible(enableSchematic::get).build());
    private final Setting<Integer> entitySpacing = sgSchematic.add(new IntSetting.Builder().name("entity-spacing").defaultValue(4).min(2).sliderMax(10).visible(enableSchematic::get).build());
    private final Setting<Boolean> dynamicArray = sgSchematic.add(new BoolSetting.Builder().name("dynamic-array").defaultValue(true).visible(enableSchematic::get).build());

    private final Setting<Boolean> enableRender = sgRender.add(new BoolSetting.Builder().name("enable-render").defaultValue(true).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode").defaultValue(ShapeMode.Both).build());
    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder().name("side-color").defaultValue(new SettingColor(197, 137, 232, 10)).build());
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder().name("line-color").defaultValue(new SettingColor(197, 137, 232)).build());

    private final Pool<EntityBuilder> entityBuilderPool = new Pool<>(EntityBuilder::new);
    private final ArrayList<EntityBuilder> entities = new ArrayList<>();
    private final BuilderState state = new BuilderState();

    public IronGolemPlus() { super(AddonTemplate.CATEGORY, "IronGolemPlus", "Builds golems/withers efficiently."); }

    @Override
    public void onActivate() {
        state.reset(this);
        if (lockOrientationOnActivate.get() && mc.player != null) { state.orientationLocked = true; state.lockedYaw = mc.player.getYaw(); }
    }

    @Override
    public void onDeactivate() { state.reset(this); entities.forEach(entityBuilderPool::free); }

    // 合并到单个tick事件，避免Pre/Post分开导致的延迟
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        
        // 延迟检查
        if (state.placeDelayTimer > 0) { state.placeDelayTimer--; return; }
        
        // 更新实体缓存
        updateNearbyEntitiesCache();
        
        // 搜索新位置
        if (state.needsSearch) { 
            findAndPrioritizeSpots(); 
            state.needsSearch = false; 
            if (entities.isEmpty() && !enableSchematic.get()) return;
        }

        // 检查资源
        BuildTarget target = buildTarget.get();
        FindItemResult body = InvUtils.findInHotbar(target.bodyItem), head = InvUtils.findInHotbar(target.headItem);
        if (!body.found() || !head.found()) { 
            if (!state.resourcesChecked) { error("Resources missing."); state.resourcesChecked = true; } 
            return; 
        }
        state.resourcesChecked = false;

        // 执行建造
        if (processCurrentEntity(body, head)) {
            entityBuilderPool.free(state.currentEntity); 
            state.currentEntity = null;
            state.needsSearch = true; 
        }
    }

    private void findAndPrioritizeSpots() {
        entities.forEach(entityBuilderPool::free); entities.clear();
        if (!enableSchematic.get()) {
            BlockIterator.register(horizontalRadius.get(), verticalRadius.get(), (pos, state) -> { if (isValidSpawn(pos)) entities.add(entityBuilderPool.get().set(pos)); });
            return;
        }
        boolean needCalc = dynamicArray.get() || state.schematicPositions.isEmpty() || state.schematicIndex >= state.schematicPositions.size();
        if (needCalc) {
            BlockPos center = mc.player.getBlockPos();
            if (!center.equals(state.lastArrayCenter) || state.schematicIndex >= state.schematicPositions.size()) {
                state.schematicPositions.clear(); state.schematicIndex = 0; findArrayPositions(); state.lastArrayCenter = center;
            }
        }
    }

    private boolean processCurrentEntity(FindItemResult body, FindItemResult head) {
        if (state.currentEntity == null) { 
            state.currentEntity = selectNextEntity(); 
            if (state.currentEntity == null) { state.needsSearch = true; return false; } 
        }

        GolemStep step = buildTarget.get().steps.get(state.currentEntity.stepIndex);
        BlockPos placePos = rotateBlockPos(state.currentEntity.foot, step.relativePos());
        FindItemResult item = step.requiredItem == buildTarget.get().bodyItem ? body : head;

        // 尝试放置，成功才增加延迟
        if (BlockUtils.place(placePos, item, true, -50)) {
            state.currentEntity.stepIndex++;
            state.placeDelayTimer = delay.get(); // 只有成功后才延迟
            return state.currentEntity.stepIndex >= buildTarget.get().steps.size();
        }
        
        // 放置失败立即尝试下一个（不延迟）
        return false;
    }

    private EntityBuilder selectNextEntity() {
        if (enableSchematic.get()) return selectNextEntityFromArray();
        if (entities.isEmpty()) { state.needsSearch = true; return null; }
        switch (priority.get()) {
            case Closest: entities.sort(Comparator.comparingDouble(e -> PlayerUtils.distanceTo(e.foot))); break;
            case Furthest: entities.sort((e1, e2) -> Double.compare(PlayerUtils.distanceTo(e2.foot), PlayerUtils.distanceTo(e1.foot))); break;
            case Random: Collections.shuffle(entities); break;
        }
        for (EntityBuilder e : entities) { if (isValidSpawn(e.foot)) return e; }
        state.needsSearch = true; return null;
    }

    private EntityBuilder selectNextEntityFromArray() {
        while (state.schematicIndex < state.schematicPositions.size()) {
            BlockPos pos = state.schematicPositions.get(state.schematicIndex++);
            if (isValidSpawn(pos)) return entityBuilderPool.get().set(pos);
        }
        if (dynamicArray.get()) { state.schematicPositions.clear(); state.schematicIndex = 0; findArrayPositions(); return selectNextEntityFromArray(); }
        return null;
    }

    private void findArrayPositions() {
        int size = arraySize.get(), space = entitySpacing.get(), rad = horizontalRadius.get();
        int pY = mc.player.getBlockY();
        int baseY = blueprintPosition.get() == BlueprintPosition.PlayerLevel ? pY : (blueprintPosition.get() == BlueprintPosition.AbovePlayer ? Math.min(252, pY + 3) : Math.max(1, pY - 3));
        int cX = mc.player.getBlockX(), cZ = mc.player.getBlockZ();
        int sX = cX - (size * space) / 2, sZ = cZ - (size * space) / 2;
        List<BlockPos> valid = new ArrayList<>();
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int eX = sX + x * space, eZ = sZ + z * space;
                BlockPos foot = new BlockPos(eX, baseY, eZ);
                if ((eX-cX)*(eX-cX) + (eZ-cZ)*(eZ-cZ) <= rad*rad && isValidSpawn(foot)) valid.add(foot);
            }
        }
        valid.sort(Comparator.comparingDouble(PlayerUtils::distanceTo));
        state.schematicPositions.addAll(valid);
    }

    private boolean isValidSpawn(BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() > 252) return false;

        for (GolemStep step : buildTarget.get().steps) {
            BlockPos rPos = rotateBlockPos(pos, step.relativePos());
            BlockState bs = mc.world.getBlockState(rPos);
            if (!bs.isReplaceable()) return false;
            if (bs.getBlock().asItem() == buildTarget.get().bodyItem || bs.getBlock().asItem() == buildTarget.get().headItem) return false;
            if (!mc.world.canPlace(Blocks.STONE.getDefaultState(), rPos, ShapeContext.absent())) return false;
        }

        int rotSteps = Math.round(((state.lockedYaw % 360) + 360) % 360 / 90f) & 3;
        Box box = state.orientationLocked ? 
            (rotSteps % 2 == 0 ? new Box(pos.getX()-1.5, pos.getY(), pos.getZ()-0.5, pos.getX()+1.5, pos.getY()+3, pos.getZ()+0.5) : new Box(pos.getX()-0.5, pos.getY(), pos.getZ()-1.5, pos.getX()+0.5, pos.getY()+3, pos.getZ()+1.5))
            : new Box(pos).expand(0.5, 3, 0.5);
        
        Class<? extends Entity> targetClass = buildTarget.get().targetClass;
        
        for (Entity e : state.nearbyEntities) {
            if (e == mc.player) continue;
            if (e instanceof PlayerEntity) {
                if (avoidPlayers.get() && e.getBoundingBox().intersects(box)) return false;
                continue;
            }
            if (targetClass.isInstance(e) && e.getBoundingBox().intersects(box)) return false;
        }

        return true;
    }

    private void updateNearbyEntitiesCache() { if (mc.player == null) return; state.nearbyEntities.clear(); state.nearbyEntities.addAll(mc.world.getOtherEntities(mc.player, mc.player.getBoundingBox().expand(PLAYER_ENTITY_SEARCH_RANGE))); }

    @EventHandler 
    private void onRender(Render3DEvent event) { 
        if (!enableRender.get()) return; 
        if (enableSchematic.get()) for (int i = state.schematicIndex; i < state.schematicPositions.size(); i++) renderEntity(event, state.schematicPositions.get(i)); 
        if (state.currentEntity != null) renderEntity(event, state.currentEntity.foot); 
    }
    
    private void renderEntity(Render3DEvent event, BlockPos foot) { for (GolemStep s : buildTarget.get().steps) event.renderer.box(rotateBlockPos(foot, s.relativePos()), sideColor.get(), lineColor.get(), shapeMode.get(), 0); }

    private BlockPos rotateBlockPos(BlockPos foot, BlockPos off) { return state.orientationLocked ? foot.add(rotateOffset(off, Math.round(((state.lockedYaw % 360) + 360) % 360 / 90f) & 3)) : foot.add(off); }
    
    private BlockPos rotateOffset(BlockPos o, int r) {
        int x = o.getX(), z = o.getZ();
        switch (r) {
            case 1: return new BlockPos(-z, o.getY(), x);
            case 2: return new BlockPos(-x, o.getY(), -z);
            case 3: return new BlockPos(z, o.getY(), -x);
            default: return o;
        }
    }

    public enum Priority { Closest, Furthest, Random }
    public enum BlueprintPosition { PlayerLevel, AbovePlayer, BelowPlayer }

    private static class GolemStep {
        public final int x, y, z;
        public final Item requiredItem;
        public GolemStep(int x, int y, int z, Item item) { this.x = x; this.y = y; this.z = z; this.requiredItem = item; }
        public BlockPos relativePos() { return new BlockPos(x, y, z); }
    }
    
    private static class EntityBuilder {
        public int stepIndex;
        public final BlockPos.Mutable foot = new BlockPos.Mutable();
        public EntityBuilder set(BlockPos pos) { stepIndex = 0; foot.set(pos); return this; }
    }

    private static class BuilderState {
        EntityBuilder currentEntity; List<Entity> nearbyEntities = new ArrayList<>(); boolean needsSearch = true; int placeDelayTimer = 0;
        List<BlockPos> schematicPositions = new ArrayList<>(); int schematicIndex = 0; BlockPos lastArrayCenter = null; boolean resourcesChecked = false;
        boolean orientationLocked = false; float lockedYaw = 0f;
        void reset(IronGolemPlus m) { m.entities.clear(); currentEntity = null; needsSearch = true; placeDelayTimer = 0; schematicPositions.clear(); schematicIndex = 0; lastArrayCenter = null; resourcesChecked = false; nearbyEntities.clear(); orientationLocked = false; }
    }

    @Override public String getInfoString() { return "[" + buildTarget.get().name + (state.currentEntity != null ? " " + state.currentEntity.stepIndex + "/" + buildTarget.get().steps.size() + "]" : "]"); }
}