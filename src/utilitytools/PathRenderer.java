package utilitytools;

import arc.Core;
import arc.func.Cons;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.struct.FloatSeq;
import arc.struct.IntSet;
import arc.struct.IntSet.IntSetIterator;
import arc.struct.LongMap;
import arc.struct.LongSeq;
import arc.struct.Seq;
import arc.util.Time;
import arc.util.Tmp;
import java.util.Arrays;
import mindustry.Vars;
import mindustry.ai.Pathfinder;
import mindustry.ai.types.CommandAI;
import mindustry.ai.types.LogicAI;
import mindustry.game.SpawnGroup;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.logic.LUnitControl;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitFactory;

public class PathRenderer {
    public static class PathCache {
        public float[] data = new float[0];
        public int size;
        public float lastUpdateTime = -9999f;
        public float lastUsedTime;
        public int costType;

        public void ensureCapacity(int required) {
            if (data.length < required) {
                data = Arrays.copyOf(data, Math.max(Math.max(data.length * 2, 64), required));
            }
        }
    }

    private static final int COST_COUNT = 6;
    private static final int MAX_UPDATES_PER_FRAME = 8;
    private static final int MAX_SPAWN_STEPS = 1200;
    private static final float UPDATE_INTERVAL = 15f;
    private static final float SPAWN_UPDATE_INTERVAL = 60f;
    private static final float FACTORY_SCAN_INTERVAL = 30f;
    private static final float CLEANUP_AGE = 60f;
    private static final int CULLING_THRESHOLD = 300;
    private static final float CULLING_GROW = 500f;

    private static final Color[] COST_COLORS = new Color[]{
        Color.valueOf("ff4d4d"), // ground
        Color.valueOf("50c8ff"), // naval
        Color.valueOf("b44dff"), // legs
        Color.valueOf("ff9a3c"), // hover
        Color.valueOf("ff5ca8"), // neoplasm
        Color.valueOf("d0ff5c"), // extra
        Color.valueOf("ffe04d")  // flying
    };

    private final ClientPathfinder clientPathfinder = new ClientPathfinder();
    private final LongMap<PathCache> unitCache = new LongMap<>();
    private final LongMap<PathCache> spawnCache = new LongMap<>();
    private final LongSeq keysToRemove = new LongSeq();
    // Flat buffer (x1, y1, x2, y2 per factory) to avoid per-scan array allocations
    private final FloatSeq factoryTargets = new FloatSeq();
    private final IntSet activeTeams = new IntSet();
    private final Vec2 tmpTarget = new Vec2();

    // Reusable per-frame state & lambdas (zero GC churn on Android)
    private boolean frameCrux;
    private Team framePlayerTeam;
    private float frameNow;
    private float camMinX, camMaxX, camMinY, camMaxY;
    private boolean hasCam;

    private final Cons<Unit> unitUpdateCons = this::updateUnit;
    private final Cons<Unit> unitDrawCons = this::drawUnit;
    private final Cons<Building> factoryScanCons = this::scanFactoryBuilding;

    private float lastCleanup;
    private float lastFactoryScan;
    private int frameUpdates;

    public void clear() {
        clientPathfinder.clear();
        unitCache.clear();
        spawnCache.clear();
        factoryTargets.clear();
        keysToRemove.clear();
    }

    public void invalidate() {
        clientPathfinder.invalidateAll();
        for (LongMap.Entry<PathCache> e : spawnCache.entries()) {
            if (e.value != null) e.value.lastUpdateTime = -9999f;
        }
        for (LongMap.Entry<PathCache> e : unitCache.entries()) {
            if (e.value != null) e.value.lastUpdateTime = -9999f;
        }
        lastFactoryScan = -9999f;
    }

    private boolean isPlayerCrux(Team pTeam) {
        return pTeam != null && pTeam.name != null && pTeam.name.equalsIgnoreCase("crux");
    }

    private Color colorForCost(int ct) {
        return (ct >= 0 && ct < COST_COLORS.length) ? COST_COLORS[ct] : COST_COLORS[0];
    }

    public void update() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.world == null || Vars.pathfinder == null || Vars.player == null) return;

        framePlayerTeam = Vars.player.team();
        if (framePlayerTeam == null) return;
        frameCrux = isPlayerCrux(framePlayerTeam);
        frameNow = Time.time;

        if (frameNow - lastCleanup > 30f) {
            lastCleanup = frameNow;
            cleanupCache(unitCache, frameNow);
            cleanupCache(spawnCache, frameNow);
        }

        if (frameNow - lastFactoryScan > FACTORY_SCAN_INTERVAL) {
            lastFactoryScan = frameNow;
            factoryTargets.clear();
            Groups.build.each(factoryScanCons);
        }

        if (!frameCrux) {
            updateSpawnPaths(frameNow, framePlayerTeam);
        }

        frameUpdates = 0;
        int total = Groups.unit.size();
        if (total > CULLING_THRESHOLD && Core.camera != null) {
            Rect bounds = Core.camera.bounds(Tmp.r1).grow(CULLING_GROW);
            Groups.unit.intersect(bounds.x, bounds.y, bounds.width, bounds.height, unitUpdateCons);
        } else {
            Groups.unit.each(unitUpdateCons);
        }
    }

    private void cleanupCache(LongMap<PathCache> map, float now) {
        keysToRemove.clear();
        for (LongMap.Entry<PathCache> e : map.entries()) {
            if (e.value != null && now - e.value.lastUsedTime > CLEANUP_AGE) {
                keysToRemove.add(e.key);
            }
        }
        for (int i = 0; i < keysToRemove.size; i++) {
            map.remove(keysToRemove.get(i));
        }
    }

    private void scanFactoryBuilding(Building b) {
        if (b == null || b.team == null || b.team == framePlayerTeam) return;
        Vec2 cmd = null;
        if (b instanceof UnitFactory.UnitFactoryBuild uf) {
            cmd = uf.commandPos;
        } else if (b instanceof Reconstructor.ReconstructorBuild rc) {
            cmd = rc.commandPos;
        } else if (b instanceof UnitAssembler.UnitAssemblerBuild ua) {
            cmd = ua.commandPos;
        }
        if (cmd != null) {
            factoryTargets.add(b.x, b.y, cmd.x, cmd.y);
        }
    }

    private void updateSpawnPaths(float now, Team pTeam) {
        if (Vars.state.rules == null || Vars.spawner == null) return;
        if (Vars.state.rules.waveTeam != null && pTeam == Vars.state.rules.waveTeam) return;

        activeTeams.clear();
        for (int i = 0; i < Vars.state.rules.spawns.size; i++) {
            SpawnGroup g = Vars.state.rules.spawns.get(i);
            Team t = Vars.state.rules.waveTeam;
            if (t != null && t != pTeam) {
                activeTeams.add(t.id);
            }
        }

        Seq<Tile> spawns = Vars.spawner.getSpawns();
        if (spawns == null || spawns.size == 0) return;

        for (IntSetIterator it = activeTeams.iterator(); it.hasNext; ) {
            Team team = Team.get(it.next());
            if (team == null) continue;

            for (int ct = 0; ct < COST_COUNT; ct++) {
                for (int i = 0; i < spawns.size; i++) {
                    Tile sp = spawns.get(i);
                    if (sp == null) continue;
                    long key = (((long) sp.pos()) << 32) | ((long) ct << 16) | (long) team.id;
                    PathCache cache = spawnCache.get(key);
                    if (cache == null) {
                        cache = new PathCache();
                        cache.costType = ct;
                        spawnCache.put(key, cache);
                    }
                    if (now - cache.lastUpdateTime > SPAWN_UPDATE_INTERVAL) {
                        traceFlowfieldPath(sp, team, ct, cache, MAX_SPAWN_STEPS, true);
                        cache.lastUpdateTime = now + Mathf.random(0f, 15f);
                        cache.lastUsedTime = now;
                    }
                }
            }
        }
    }

    private void updateUnit(Unit unit) {
        if (unit == null || unit.dead() || unit.type == null || unit.isPlayer()) return;
        if (unit.team == framePlayerTeam) return;
        if (unit.controller() instanceof LogicAI logic) {
            if (logic.control != LUnitControl.pathfind && logic.control != LUnitControl.autoPathfind) return;
        }

        Vec2 cmd = getCommandTarget(unit);
        if (frameCrux && cmd == null) return;
        if (unit.isFlying() && cmd == null) return;

        long key = cmd != null
            ? (((long) unit.id) << 32) | (long) Point2.pack((int) (cmd.x / 8f), (int) (cmd.y / 8f))
            : (((long) Point2.pack(unit.tileX(), unit.tileY())) << 32) | ((long) ClientPathfinder.getUnitCostType(unit) << 8) | (long) unit.team.id;

        PathCache cache = unitCache.get(key);
        if (cache == null || frameNow - cache.lastUpdateTime > UPDATE_INTERVAL) {
            if (cache == null) {
                cache = new PathCache();
                cache.costType = unit.isFlying() ? 6 : ClientPathfinder.getUnitCostType(unit);
                unitCache.put(key, cache);
            }
            if (frameUpdates < MAX_UPDATES_PER_FRAME) {
                if (cmd != null) {
                    if (frameCrux || unit.isFlying()) {
                        cache.ensureCapacity(4);
                        cache.data[0] = unit.x;
                        cache.data[1] = unit.y;
                        cache.data[2] = cmd.x;
                        cache.data[3] = cmd.y;
                        cache.size = 4;
                    } else {
                        clientPathfinder.findCommandedPath(unit, cmd, getMaxSteps(), cache);
                    }
                } else {
                    Tile t = unit.tileOn();
                    if (t != null) {
                        traceFlowfieldPath(t, unit.team, ClientPathfinder.getUnitCostType(unit), cache, getMaxSteps(), true);
                    } else {
                        cache.size = 0;
                    }
                }
                cache.lastUpdateTime = frameNow + Mathf.random(3f, 8f);
                frameUpdates++;
            }
        }
    }

    private void traceFlowfieldPath(Tile start, Team team, int costType, PathCache cache, int maxSteps, boolean compress) {
        boolean isClient = Vars.net != null && Vars.net.client();
        ClientPathfinder.ClientFlowfield clientField = isClient
            ? clientPathfinder.getOrUpdateFlowfield(team, costType)
            : null;
        Pathfinder.Flowfield hostField = isClient
            ? null
            : Vars.pathfinder.getField(team, costType, Pathfinder.fieldCore);

        if (isClient ? clientField == null : hostField == null) {
            cache.size = 0;
            return;
        }

        cache.ensureCapacity(256);
        int idx = 0;
        cache.data[idx++] = start.worldx();
        cache.data[idx++] = start.worldy();

        Tile cur = start;
        int lastDx = -2, lastDy = -2;

        for (int i = 0; i < maxSteps; i++) {
            Tile next = isClient
                ? clientPathfinder.getTargetTile(cur, clientField)
                : Vars.pathfinder.getTargetTile(cur, hostField);
            if (next == null || next == cur) break;

            int dx = next.x - cur.x;
            int dy = next.y - cur.y;
            if (!compress || dx != lastDx || dy != lastDy) {
                if (!compress || i > 0) {
                    if (idx + 2 > cache.data.length) cache.ensureCapacity(cache.data.length * 2);
                    cache.data[idx++] = cur.worldx();
                    cache.data[idx++] = cur.worldy();
                }
                lastDx = dx;
                lastDy = dy;
            }
            cur = next;
        }

        if (idx + 2 > cache.data.length) cache.ensureCapacity(cache.data.length * 2);
        cache.data[idx++] = cur.worldx();
        cache.data[idx++] = cur.worldy();
        cache.size = idx;
    }

    public void draw() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.world == null || Vars.player == null) return;

        framePlayerTeam = Vars.player.team();
        if (framePlayerTeam == null) return;
        frameCrux = isPlayerCrux(framePlayerTeam);
        frameNow = Time.time;

        hasCam = (Core.camera != null);
        if (hasCam) {
            float hw = Core.camera.width * 0.5f + 32f;
            float hh = Core.camera.height * 0.5f + 32f;
            camMinX = Core.camera.position.x - hw;
            camMaxX = Core.camera.position.x + hw;
            camMinY = Core.camera.position.y - hh;
            camMaxY = Core.camera.position.y + hh;
        }

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI);
        Lines.stroke(1f);

        if (!frameCrux) {
            for (LongMap.Entry<PathCache> e : spawnCache.entries()) {
                PathCache c = e.value;
                if (c != null && c.size >= 4) {
                    c.lastUsedTime = frameNow;
                    drawPolyline(c.data, c.size, colorForCost(c.costType), 0.75f);
                }
            }
        }

        // Enemy factory rally target lines (camera-culled)
        if (factoryTargets.size >= 4) {
            Draw.color(colorForCost(0), 0.85f);
            float[] items = factoryTargets.items;
            for (int i = 0; i < factoryTargets.size; i += 4) {
                float x1 = items[i], y1 = items[i + 1], x2 = items[i + 2], y2 = items[i + 3];
                if (segmentVisible(x1, y1, x2, y2)) {
                    Lines.line(x1, y1, x2, y2);
                    Fill.circle(x2, y2, 2.5f);
                }
            }
        }

        int total = Groups.unit.size();
        if (total > CULLING_THRESHOLD && hasCam) {
            Rect bounds = Core.camera.bounds(Tmp.r1).grow(CULLING_GROW);
            Groups.unit.intersect(bounds.x, bounds.y, bounds.width, bounds.height, unitDrawCons);
        } else {
            Groups.unit.each(unitDrawCons);
        }

        Draw.z(prevZ);
        Draw.reset();
    }

    private void drawUnit(Unit unit) {
        if (unit == null || unit.dead() || unit.type == null || unit.isPlayer()) return;
        if (unit.team == framePlayerTeam) return;

        Vec2 cmd = getCommandTarget(unit);
        if (cmd != null) {
            Color col = colorForCost(unit.isFlying() ? 6 : ClientPathfinder.getUnitCostType(unit));
            if (frameCrux || unit.isFlying()) {
                if (segmentVisible(unit.x, unit.y, cmd.x, cmd.y)) {
                    Draw.color(col, 0.9f);
                    Lines.line(unit.x, unit.y, cmd.x, cmd.y);
                    Fill.circle(cmd.x, cmd.y, 2.5f);
                }
                return;
            }
        } else if (frameCrux) {
            return;
        }

        if (unit.isFlying()) {
            CoreBlock.CoreBuild core = Vars.state.teams.closestCore(unit.x, unit.y, framePlayerTeam);
            if (core != null && segmentVisible(unit.x, unit.y, core.x, core.y)) {
                Draw.color(colorForCost(6), 0.75f);
                Lines.line(unit.x, unit.y, core.x, core.y);
            }
            return;
        }

        long key = cmd != null
            ? (((long) unit.id) << 32) | (long) Point2.pack((int) (cmd.x / 8f), (int) (cmd.y / 8f))
            : (((long) Point2.pack(unit.tileX(), unit.tileY())) << 32) | ((long) ClientPathfinder.getUnitCostType(unit) << 8) | (long) unit.team.id;

        PathCache cache = unitCache.get(key);
        if (cache == null || cache.size < 4) return;
        cache.lastUsedTime = frameNow;
        cache.data[0] = unit.x;
        cache.data[1] = unit.y;
        drawPolyline(cache.data, cache.size, colorForCost(cache.costType), 0.85f);
    }

    private boolean segmentVisible(float x1, float y1, float x2, float y2) {
        if (!hasCam) return true;
        return !(Math.max(x1, x2) < camMinX || Math.min(x1, x2) > camMaxX
            || Math.max(y1, y2) < camMinY || Math.min(y1, y2) > camMaxY);
    }

    private void drawPolyline(float[] data, int size, Color col, float alpha) {
        Draw.color(col, alpha);
        for (int i = 0; i < size - 2; i += 2) {
            float x1 = data[i], y1 = data[i + 1], x2 = data[i + 2], y2 = data[i + 3];
            if (segmentVisible(x1, y1, x2, y2)) {
                Lines.line(x1, y1, x2, y2);
            }
        }
    }

    private Vec2 getCommandTarget(Unit unit) {
        if (unit.controller() instanceof CommandAI cai) {
            if (cai.attackTarget != null) {
                return tmpTarget.set(cai.attackTarget.x(), cai.attackTarget.y());
            }
            if (cai.hasCommand() && cai.targetPos != null) {
                return cai.targetPos;
            }
        }
        if (unit.controller() instanceof LogicAI logic && logic.control == LUnitControl.pathfind) {
            return tmpTarget.set(logic.moveX, logic.moveY);
        }
        return null;
    }

    private int getMaxSteps() {
        int total = Groups.unit.size();
        if (total > 2000) return 150;
        if (total > 1000) return 250;
        if (total > 500) return 400;
        return 800;
    }
}
