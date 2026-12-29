package utilitytools;

import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.struct.IntFloatMap;
import arc.struct.IntIntMap;
import arc.struct.IntQueue;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.struct.LongMap;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Time;
import java.util.Arrays;
import java.util.PriorityQueue;
import mindustry.Vars;
import mindustry.ai.Pathfinder;
import mindustry.ai.Pathfinder.PathCost;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.meta.BlockFlag;

public class ClientPathfinder {

    public static class ClientFlowfield {
        public final Team team;
        public final int costType;
        public int[] weights = new int[0];
        public short[] searches = new short[0];
        public int search;
        public float lastUpdateTime = -9999f;
        public boolean valid;
        public boolean dirty;

        public ClientFlowfield(Team team, int costType) {
            this.team = team;
            this.costType = costType;
        }
    }

    private static class AStarNode implements Comparable<AStarNode> {
        final int pos;
        final float gScore;
        final float fScore;

        AStarNode(int pos, float gScore, float fScore) {
            this.pos = pos;
            this.gScore = gScore;
            this.fScore = fScore;
        }

        @Override
        public int compareTo(AStarNode o) {
            return Float.compare(this.fScore, o.fScore);
        }
    }

    private static final float FLOWFIELD_REFRESH_INTERVAL = 60f;
    private static final float DIRTY_MIN_INTERVAL = 15f;
    private static final int MAX_ASTAR_ITERATIONS = 600;

    private final LongMap<ClientFlowfield> flowfields = new LongMap<>();
    private final IntQueue frontier = new IntQueue();
    private final IntFloatMap gScores = new IntFloatMap();
    private final IntIntMap cameFrom = new IntIntMap();
    private final IntSet closed = new IntSet();
    private final PriorityQueue<AStarNode> open = new PriorityQueue<>();
    private final IntSeq pathNodes = new IntSeq();

    public void clear() {
        flowfields.clear();
        frontier.clear();
        gScores.clear();
        cameFrom.clear();
        closed.clear();
        open.clear();
        pathNodes.clear();
    }

    /** Marks flowfields dirty without forcing 20 back-to-back rebuilds during rapid wall placement. */
    public void invalidateAll() {
        for (LongMap.Entry<ClientFlowfield> entry : flowfields.entries()) {
            if (entry.value != null) {
                entry.value.dirty = true;
            }
        }
    }

    public @Nullable ClientFlowfield getOrUpdateFlowfield(Team team, int costType) {
        if (Vars.world == null || Vars.state == null || team == null) return null;

        long key = (((long) costType) << 32) | (long) team.id;
        ClientFlowfield field = flowfields.get(key);
        if (field == null) {
            field = new ClientFlowfield(team, costType);
            flowfields.put(key, field);
        }

        float currentTime = Time.time;
        float age = currentTime - field.lastUpdateTime;
        boolean needsRebuild = !field.valid
            || age > FLOWFIELD_REFRESH_INTERVAL
            || (field.dirty && age > DIRTY_MIN_INTERVAL);

        if (needsRebuild) {
            updateFlowfield(field);
        }

        return field.valid ? field : null;
    }

    private void updateFlowfield(ClientFlowfield field) {
        int width = Vars.world.width();
        int height = Vars.world.height();
        int totalTiles = width * height;
        if (totalTiles <= 0) {
            field.valid = false;
            return;
        }

        if (field.weights.length != totalTiles) {
            field.weights = new int[totalTiles];
            field.searches = new short[totalTiles];
            field.search = 0;
        }

        field.search++;
        if (field.search >= Short.MAX_VALUE) {
            Arrays.fill(field.searches, (short) 0);
            field.search = 1;
        }

        frontier.clear();
        int seeded = 0;

        // 1. All enemy cores (supports 3+ teams, Serpulo & Erekir)
        Seq<Building> cores = Vars.indexer.getEnemy(field.team, BlockFlag.core);
        if (cores != null) {
            for (int i = 0; i < cores.size; i++) {
                Building core = cores.get(i);
                if (core != null && core.tile != null) {
                    int pos = core.tile.x + core.tile.y * width;
                    if (pos >= 0 && pos < totalTiles && field.searches[pos] != field.search) {
                        field.weights[pos] = 0;
                        field.searches[pos] = (short) field.search;
                        frontier.addFirst(pos);
                        seeded++;
                    }
                }
            }
        }

        // Fallback for MP fog-of-war: seed player team cores directly
        if (seeded == 0 && Vars.player != null && Vars.player.team() != null && Vars.state.teams != null) {
            Team pTeam = Vars.player.team();
            if (pTeam != field.team) {
                Seq<? extends Building> pCores = Vars.state.teams.cores(pTeam);
                if (pCores != null) {
                    for (int i = 0; i < pCores.size; i++) {
                        Building core = pCores.get(i);
                        if (core != null && core.tile != null) {
                            int pos = core.tile.x + core.tile.y * width;
                            if (pos >= 0 && pos < totalTiles && field.searches[pos] != field.search) {
                                field.weights[pos] = 0;
                                field.searches[pos] = (short) field.search;
                                frontier.addFirst(pos);
                                seeded++;
                            }
                        }
                    }
                }
            }
        }

        // 2. Wave spawns for defaultTeam
        if (Vars.state.rules != null && Vars.state.rules.waves
            && field.team == Vars.state.rules.defaultTeam && Vars.spawner != null) {
            Seq<Tile> spawns = Vars.spawner.getSpawns();
            if (spawns != null) {
                for (int i = 0; i < spawns.size; i++) {
                    Tile spawn = spawns.get(i);
                    if (spawn != null) {
                        int pos = spawn.x + spawn.y * width;
                        if (pos >= 0 && pos < totalTiles && field.searches[pos] != field.search) {
                            field.weights[pos] = 0;
                            field.searches[pos] = (short) field.search;
                            frontier.addFirst(pos);
                            seeded++;
                        }
                    }
                }
            }
        }

        if (seeded == 0) {
            field.valid = false;
            field.dirty = false;
            field.lastUpdateTime = Time.time;
            return;
        }

        PathCost pathCost = getPathCost(field.costType);
        boolean isNaval = (field.costType == Pathfinder.costNaval);
        int teamId = field.team.id;
        int search = field.search;
        int[] weights = field.weights;
        short[] searches = field.searches;

        try {
            while (frontier.size > 0) {
                int pos = frontier.removeLast();
                int x = pos % width;
                int y = pos / width;
                int currentWeight = weights[pos];

                for (Point2 p : Geometry.d4) {
                    int nx = x + p.x;
                    int ny = y + p.y;
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;

                    int npos = nx + ny * width;
                    if (searches[npos] == search) continue;

                    int cost = pathCost.getCost(teamId, Vars.pathfinder.get(nx, ny));
                    if (cost == -1) continue;
                    if (isNaval && cost >= 6000) continue;

                    weights[npos] = currentWeight + cost;
                    searches[npos] = (short) search;
                    frontier.addFirst(npos);
                }
            }
            field.valid = true;
            field.dirty = false;
            field.lastUpdateTime = Time.time;
        } catch (Throwable t) {
            frontier.clear();
            field.valid = false;
            field.dirty = false;
            field.lastUpdateTime = Time.time;
        }
    }

    public @Nullable Tile getTargetTile(Tile tile, @Nullable ClientFlowfield field) {
        if (tile == null || field == null || !field.valid) return null;

        int width = Vars.world.width();
        int height = Vars.world.height();
        int pos = tile.x + tile.y * width;
        if (pos < 0 || pos >= field.weights.length || field.searches[pos] != field.search) return null;

        int currentWeight = field.weights[pos];
        if (currentWeight == 0) return null;

        Tile bestTile = null;
        int minWeight = currentWeight;

        for (Point2 p : Geometry.d8) {
            int nx = tile.x + p.x;
            int ny = tile.y + p.y;
            if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;

            int npos = nx + ny * width;
            if (field.searches[npos] != field.search) continue;

            int weight = field.weights[npos];
            if (weight < minWeight) {
                if (p.x != 0 && p.y != 0) {
                    int p1 = (tile.x + p.x) + tile.y * width;
                    int p2 = tile.x + (tile.y + p.y) * width;
                    if (!isPassable(field, p1) || !isPassable(field, p2)) continue;
                }
                minWeight = weight;
                bestTile = Vars.world.tile(nx, ny);
            }
        }
        return bestTile;
    }

    private boolean isPassable(ClientFlowfield field, int pos) {
        return pos >= 0 && pos < field.weights.length && field.searches[pos] == field.search;
    }

    public void findCommandedPath(Unit unit, Vec2 targetPos, int maxSteps, PathRenderer.PathCache outCache) {
        Tile start = unit.tileOn();
        Tile end = Vars.world.tileWorld(targetPos.x, targetPos.y);
        if (start == null || end == null || start == end || unit.isFlying()) {
            outCache.ensureCapacity(4);
            outCache.data[0] = unit.x;
            outCache.data[1] = unit.y;
            outCache.data[2] = targetPos.x;
            outCache.data[3] = targetPos.y;
            outCache.size = 4;
            return;
        }

        int width = Vars.world.width();
        int height = Vars.world.height();
        int startPos = start.x + start.y * width;
        int endPos = end.x + end.y * width;
        int costType = getUnitCostType(unit);
        PathCost pathCost = getPathCost(costType);
        boolean isNaval = (costType == Pathfinder.costNaval);
        int teamId = unit.team.id;

        gScores.clear();
        cameFrom.clear();
        closed.clear();
        open.clear();

        float startH = Mathf.dst(start.x, start.y, end.x, end.y);
        open.add(new AStarNode(startPos, 0f, startH));
        gScores.put(startPos, 0f);

        int bestPos = startPos;
        float bestDist = startH;
        int iterations = 0;
        boolean reached = false;

        while (!open.isEmpty() && iterations++ < MAX_ASTAR_ITERATIONS) {
            AStarNode current = open.poll();
            if (current == null) break;
            if (current.pos == endPos) {
                reached = true;
                bestPos = endPos;
                break;
            }
            if (!closed.add(current.pos)) continue;

            int cx = current.pos % width;
            int cy = current.pos / width;
            float dist = Mathf.dst(cx, cy, end.x, end.y);
            if (dist < bestDist) {
                bestDist = dist;
                bestPos = current.pos;
            }

            for (Point2 p : Geometry.d8) {
                int nx = cx + p.x;
                int ny = cy + p.y;
                if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                int npos = nx + ny * width;
                if (closed.contains(npos)) continue;

                int cost = pathCost.getCost(teamId, Vars.pathfinder.get(nx, ny));
                if (cost == -1) continue;
                if (isNaval && cost >= 6000) continue;

                if (p.x != 0 && p.y != 0) {
                    int c1 = pathCost.getCost(teamId, Vars.pathfinder.get(cx + p.x, cy));
                    int c2 = pathCost.getCost(teamId, Vars.pathfinder.get(cx, cy + p.y));
                    if (c1 == -1 || c2 == -1) continue;
                }

                float stepDist = (p.x != 0 && p.y != 0) ? 1.414f : 1f;
                float tentativeG = current.gScore + stepDist * (1f + cost * 0.05f);
                if (tentativeG < gScores.get(npos, Float.MAX_VALUE)) {
                    cameFrom.put(npos, current.pos);
                    gScores.put(npos, tentativeG);
                    open.add(new AStarNode(npos, tentativeG, tentativeG + Mathf.dst(nx, ny, end.x, end.y)));
                }
            }
        }

        pathNodes.clear();
        int curr = bestPos;
        pathNodes.add(curr);
        while (curr != startPos && cameFrom.containsKey(curr)) {
            curr = cameFrom.get(curr);
            pathNodes.add(curr);
        }

        int count = Math.min(pathNodes.size, maxSteps);
        int req = (count + (reached ? 2 : 1)) * 2;
        outCache.ensureCapacity(req);
        float[] pts = outCache.data;
        int idx = 0;
        pts[idx++] = unit.x;
        pts[idx++] = unit.y;
        for (int i = pathNodes.size - 1, n = 0; i >= 0 && n < count; i--, n++) {
            int node = pathNodes.get(i);
            pts[idx++] = (node % width) * Vars.tilesize;
            pts[idx++] = (node / width) * Vars.tilesize;
        }
        if (reached) {
            pts[idx++] = targetPos.x;
            pts[idx++] = targetPos.y;
        }
        outCache.size = idx;
    }

    public static int getUnitCostType(Unit unit) {
        if (unit == null || unit.type == null) return Pathfinder.costGround;
        if (unit.type.naval) return Pathfinder.costNaval;
        if (unit.type.allowLegStep) return Pathfinder.costLegs;
        if (unit.type.hovering) return Pathfinder.costHover;
        return Pathfinder.costGround;
    }

    private PathCost getPathCost(int costType) {
        return (costType >= 0 && costType < Pathfinder.costTypes.size)
            ? Pathfinder.costTypes.get(costType)
            : Pathfinder.costTypes.get(0);
    }
}
