package utilitytools;

import arc.Core;
import arc.func.Cons;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.struct.IntIntMap;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.Units;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.Item;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.storage.CoreBlock;

public class AutoToolsModule {
    // AUFil (Core-only auto-fill)
    public boolean auFilOn = false;
    public int auFilMode = 0; // 0=All, 1=Empty, 2=Select
    public int coreMinStock = 20;
    public final IntIntMap blockPriority = new IntIntMap();
    private Building selectedFillTarget;
    private float nextFillTick = 0f;

    // AUDrl (Bridge/Phase highlight & helper)
    public boolean auDrlOn = false;
    public int auDrlMode = 0; // 0=Bridge, 1=Phase

    // AUUpg (Circle/Box/Select highlight & conduit upgrade colors)
    public boolean auUpgOn = false;
    public int auUpgMode = 0; // 0=Circle, 1=Box, 2=Select
    public float upgRadius = 80f;

    // AURep (Circle/Box/Auto rebuild)
    public boolean auRepOn = false;
    public int auRepMode = 0; // 0=Circle, 1=Box, 2=Auto
    public float repRadius = 120f;
    private float nextRepTick = 0f;
    private final Seq<Unit> builderUnits = new Seq<>();

    private float camMinX, camMaxX, camMinY, camMaxY;
    private boolean hasCam;
    private Team playerTeam;
    private Building bestFillBuild;
    private Item bestFillItem;
    private int bestFillPrio;
    private float bestFillDst;
    private CoreBlock.CoreBuild activeCore;

    private final Cons<Building> fillScanCons = this::scanFillBuilding;
    private final Cons<Building> drawOverlayCons = this::drawBuildingOverlay;

    public void loadSettings() {
        coreMinStock = Core.settings.getInt("ut_af_min_stock", 20);
        auFilMode = Core.settings.getInt("ut_af_mode", 0);
        auDrlMode = Core.settings.getInt("ut_drl_mode", 0);
        auUpgMode = Core.settings.getInt("ut_upg_mode", 0);
        auRepMode = Core.settings.getInt("ut_rep_mode", 0);
    }

    public void saveSettings() {
        Core.settings.put("ut_af_min_stock", coreMinStock);
        Core.settings.put("ut_af_mode", auFilMode);
        Core.settings.put("ut_drl_mode", auDrlMode);
        Core.settings.put("ut_upg_mode", auUpgMode);
        Core.settings.put("ut_rep_mode", auRepMode);
    }

    public void onTeamChange() {
        selectedFillTarget = null;
        builderUnits.clear();
        nextFillTick = 0f;
        nextRepTick = 0f;
    }

    public void clear() {
        releaseBuilders();
        onTeamChange();
    }

    public void cycleAuFilMode() {
        auFilMode = (auFilMode + 1) % 3;
        saveSettings();
        toast("AUFil: " + (auFilMode == 0 ? "All" : auFilMode == 1 ? "Empty" : "Select"));
    }

    public void cycleAuDrlMode() {
        auDrlMode = (auDrlMode + 1) % 2;
        saveSettings();
        toast("AUDrl: " + (auDrlMode == 0 ? "Bridge" : "Phase"));
    }

    public void cycleAuUpgMode() {
        auUpgMode = (auUpgMode + 1) % 3;
        saveSettings();
        toast("AUUpg: " + (auUpgMode == 0 ? "Circle" : auUpgMode == 1 ? "Box" : "Select"));
    }

    public void cycleAuRepMode() {
        if (auRepMode == 2) releaseBuilders();
        auRepMode = (auRepMode + 1) % 3;
        saveSettings();
        toast("AURep: " + (auRepMode == 0 ? "Circle" : auRepMode == 1 ? "Box" : "Auto"));
    }

    public void setAuRepEnabled(boolean on) {
        if (auRepOn && !on) {
            releaseBuilders();
        }
        auRepOn = on;
    }

    private void toast(String msg) {
        if (Vars.ui != null) Vars.ui.showInfoToast(msg, 1.5f);
    }

    public void releaseBuilders() {
        if (Vars.player == null) return;
        if (builderUnits.size > 0) {
            int[] ids = new int[builderUnits.size];
            for (int i = 0; i < builderUnits.size; i++) {
                ids[i] = builderUnits.get(i).id;
            }
            Call.unitClear(Vars.player);
            builderUnits.clear();
        }
    }

    public void showAuFilSettingsDialog() {
        BaseDialog d = new BaseDialog("AUFil Settings");
        d.cont.add("Core Min Stock: " + coreMinStock).row();
        d.cont.table(row -> {
            int[] presets = new int[]{0, 10, 20, 50, 100};
            for (int p : presets) {
                row.button(String.valueOf(p), () -> {
                    coreMinStock = p;
                    saveSettings();
                    d.hide();
                    showAuFilSettingsDialog();
                }).size(58f, 40f).pad(3f);
            }
        }).pad(8f).row();
        d.cont.button("Mode: " + (auFilMode == 0 ? "All" : auFilMode == 1 ? "Empty" : "Select"), () -> {
            cycleAuFilMode();
            d.hide();
            showAuFilSettingsDialog();
        }).size(220f, 42f).pad(6f).row();
        d.addCloseButton();
        d.show();
    }

    public void update() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;
        playerTeam = Vars.player.team();
        if (playerTeam == null) return;

        float now = Time.time;

        if (auFilOn && now >= nextFillTick) {
            nextFillTick = now + 8f;
            tickAuFil();
        }

        if (auRepOn && auRepMode == 2 && now >= nextRepTick) {
            nextRepTick = now + 30f;
            tickAuRepAuto();
        }
    }

    private void tickAuFil() {
        Unit playerUnit = Vars.player.unit();
        if (playerUnit == null || playerUnit.dead()) return;

        activeCore = playerTeam.core();
        if (activeCore == null || activeCore.items == null) return;

        // Grab+deposit only when within core reach or item is already carried
        bestFillBuild = null;
        bestFillItem = null;
        bestFillPrio = -1;
        bestFillDst = Float.MAX_VALUE;

        if (auFilMode == 2 && selectedFillTarget != null && !selectedFillTarget.dead() && selectedFillTarget.team == playerTeam) {
            scanFillBuilding(selectedFillTarget);
        } else if (Vars.indexer != null) {
            Groups.build.each(fillScanCons);
        }

        if (bestFillBuild == null || bestFillItem == null) return;

        int cap = playerUnit.type.itemCapacity;
        if (cap <= 0) return;

        // If carrying a different item, drop/clear safely
        if (playerUnit.hasItem() && playerUnit.stack.item != bestFillItem) {
            if (playerUnit.within(activeCore, Vars.itemTransferRange)) {
                Call.transferInventory(Vars.player, activeCore);
            } else {
                Call.dropItem(0f);
            }
            return;
        }

        // Request from core if empty
        if (!playerUnit.hasItem() && playerUnit.within(activeCore, Vars.itemTransferRange)) {
            int available = activeCore.items.get(bestFillItem) - coreMinStock;
            if (available >= 5) {
                int take = Math.min(available, cap);
                Call.requestItem(Vars.player, activeCore, bestFillItem, take);
            }
        }

        // Deposit into target if holding right item and in range
        if (playerUnit.hasItem() && playerUnit.stack.item == bestFillItem && playerUnit.within(bestFillBuild, Vars.itemTransferRange)) {
            Call.transferInventory(Vars.player, bestFillBuild);
        }
    }

    private void scanFillBuilding(Building b) {
        if (b == null || b.dead() || b.team != playerTeam || b == activeCore) return;
        if (b.block == null || b.items == null || b.block instanceof CoreBlock) return;
        if (!b.block.hasItems || b.block.itemCapacity <= 0) return;
        if (auFilMode == 1 && b.items.total() > 0) return;

        int prio = blockPriority.get(b.block.id, 5);
        if (prio <= 0) return;

        float dst = Mathf.dst2(Vars.player.x, Vars.player.y, b.x, b.y);
        for (int i = 0; i < Vars.content.items().size; i++) {
            Item item = Vars.content.items().get(i);
            if (item == null || !b.acceptItem(b, item)) continue;
            int need = b.block.itemCapacity - b.items.get(item);
            if (need < 5) continue;
            int avail = activeCore.items.get(item) - coreMinStock;
            if (avail < 5) continue;

            if (prio > bestFillPrio || (prio == bestFillPrio && dst < bestFillDst)) {
                bestFillPrio = prio;
                bestFillDst = dst;
                bestFillBuild = b;
                bestFillItem = item;
            }
            break;
        }
    }

    private void tickAuRepAuto() {
        Teams.TeamData data = playerTeam.data();
        if (data == null || data.plans == null || data.plans.isEmpty()) return;

        // Pick nearest non-explosive broken block plan
        Teams.BlockPlan bestPlan = null;
        float bestDst = Float.MAX_VALUE;
        for (int i = 0; i < data.plans.size; i++) {
            Teams.BlockPlan plan = data.plans.get(i);
            if (plan == null) continue;
            Block block = Vars.content.block(plan.block);
            if (block == null) continue;
            if (isExplosiveBlock(block)) continue;
            float d = Mathf.dst2(Vars.player.x, Vars.player.y, plan.x * Vars.tilesize, plan.y * Vars.tilesize);
            if (d < bestDst) {
                bestDst = d;
                bestPlan = plan;
            }
        }
                if (bestPlan == null) return;
        final Teams.BlockPlan targetPlan = bestPlan;

        builderUnits.clear();
        Groups.unit.each(u -> {
            if (u == null || u.dead() || u.team != playerTeam || u.isPlayer()) return;
            if (u.type == UnitTypes.poly || u.type == UnitTypes.mega) {
                builderUnits.add(u);
                u.clearBuilding();
                u.addBuild(new BuildPlan(targetPlan.x, targetPlan.y, targetPlan.rotation, Vars.content.block(targetPlan.block)));
            }
        });
    }

    private boolean isExplosiveBlock(Block block) {
        if (block == null) return false;
        String name = block.name.toLowerCase();
        return name.contains("thorium-reactor") || name.contains("impact-reactor")
            || name.contains("neoplasia") || name.contains("flux-reactor");
    }

    public void draw() {
        if (!auFilOn && !auDrlOn && !auUpgOn && !auRepOn) return;
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;
        playerTeam = Vars.player.team();
        if (playerTeam == null) return;

        hasCam = (Core.camera != null);
        if (hasCam) {
            float hw = Core.camera.width * 0.5f + 48f;
            float hh = Core.camera.height * 0.5f + 48f;
            camMinX = Core.camera.position.x - hw;
            camMaxX = Core.camera.position.x + hw;
            camMinY = Core.camera.position.y - hh;
            camMaxY = Core.camera.position.y + hh;
        }

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI);
        Lines.stroke(1.4f);

        // AUFil green target box (#32ff6a)
        if (auFilOn && bestFillBuild != null && !bestFillBuild.dead()) {
            float s = bestFillBuild.block.size * Vars.tilesize;
            Draw.color(Color.valueOf("32ff6a"), 0.9f);
            Lines.rect(bestFillBuild.x - s * 0.5f, bestFillBuild.y - s * 0.5f, s, s);
        }

        if (auDrlOn || auUpgOn) {
            Groups.build.each(drawOverlayCons);
        }

        // AURep highlights for broken block plans (non-explosive cyan, explosive red)
        if (auRepOn) {
            Teams.TeamData data = playerTeam.data();
            if (data != null && data.plans != null) {
                for (int i = 0; i < data.plans.size; i++) {
                    Teams.BlockPlan p = data.plans.get(i);
                    if (p == null) continue;
                    float wx = p.x * Vars.tilesize;
                    float wy = p.y * Vars.tilesize;
                    if (hasCam && (wx < camMinX || wx > camMaxX || wy < camMinY || wy > camMaxY)) continue;
                    Block blk = Vars.content.block(p.block);
                    float sz = blk != null ? blk.size * Vars.tilesize : Vars.tilesize;
                    Draw.color(isExplosiveBlock(blk) ? Color.scarlet : Color.cyan, 0.75f);
                    Lines.rect(wx - sz * 0.5f, wy - sz * 0.5f, sz, sz);
                }
            }
        }

        Draw.z(prevZ);
        Draw.reset();
    }

    private void drawBuildingOverlay(Building b) {
        if (b == null || b.dead() || b.team != playerTeam || b.block == null) return;
        if (hasCam && (b.x < camMinX || b.x > camMaxX || b.y < camMinY || b.y > camMaxY)) return;
        float sz = b.block.size * Vars.tilesize;

        if (auDrlOn && b.block instanceof Drill) {
            Draw.color(auDrlMode == 0 ? Color.valueOf("ffd700") : Color.valueOf("b44dff"), 0.65f);
            Lines.rect(b.x - sz * 0.5f, b.y - sz * 0.5f, sz, sz);
        }

        if (auUpgOn && b.block instanceof Conduit) {
            Color c = null;
            if (b.block == Blocks.conduit) c = Color.valueOf("7fd8ff");
            else if (b.block == Blocks.pulseConduit) c = Color.valueOf("b44dff");
            else if (b.block == Blocks.bridgeConduit) c = Color.valueOf("ffd700");
            if (c != null) {
                Draw.color(c, 0.8f);
                Lines.rect(b.x - sz * 0.5f, b.y - sz * 0.5f, sz, sz);
            }
        }
    }
}
