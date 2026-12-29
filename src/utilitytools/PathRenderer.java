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
    private final Cons<Unit>
