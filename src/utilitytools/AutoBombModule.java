package utilitytools;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.IntSeq;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.Item;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.storage.CoreBlock;

public class AutoBombModule {
    public boolean active = false;
    public boolean unloadMode = false;
    public int speedLevel = 1; // 0=Slow, 1=Normal, 2=Fast, 3=Ultra
    public int actionMode = 0; // 0=Off, 1=AutoAttack, 2=ManualAttack, 3=Spin, 4=Gather

    private float nextTick = 0f;
    private float spinAngle = 0f;
    private final Seq<Unit> squad = new Seq<>();
    private final IntSeq tmpIds = new IntSeq();
    private final Vec2 tmpPos = new Vec2();

    public void onTeamChange() {
        squad.clear();
        actionMode = 0;
        active = false;
    }

    public void clear() {
        squad.clear();
        actionMode = 0;
        active = false;
    }

    public void showDialog() {
        BaseDialog d = new BaseDialog("Auto-Bomb");
        d.cont.button("Enabled: " + (active ? "[lime]ON" : "[scarlet]OFF"), () -> {
            active = !active;
            d.hide();
            showDialog();
        }).size(220f, 40f).pad(4f).row();

        d.cont.button("Mode: " + (unloadMode ? "Unload" : "Bomb"), () -> {
            unloadMode = !unloadMode;
            d.hide();
            showDialog();
        }).size(220f, 40f).pad(4f).row();

        String[] speeds = {"Slow", "Normal", "Fast", "Ultra"};
        d.cont.button("Speed: " + speeds[speedLevel], () -> {
            speedLevel = (speedLevel + 1) % 4;
            d.hide();
            showDialog();
        }).size(220f, 40f).pad(4f).row();

        d.cont.table(row -> {
            row.button("Auto Atk", () -> {
                actionMode = (actionMode == 1 ? 0 : 1);
                d.hide();
                showDialog();
            }).size(110f, 40f).pad(3f);
            row.button("Spin", () -> {
                actionMode = (actionMode == 3 ? 0 : 3);
                d.hide();
                showDialog();
            }).size(110f, 40f).pad(3f);
            row.button("Gather", () -> {
                actionMode = (actionMode == 4 ? 0 : 4);
                d.hide();
                showDialog();
            }).size(110f, 40f).pad(3f);
        }).pad(4f).row();

        String[] actNames = {"Idle", "Auto Attack", "Manual Attack", "Spin (CCW)", "Gather (10t ring)"};
        d.cont.add("Action: " + actNames[actionMode]).pad(4f).row();
        d.addCloseButton();
        d.show();
    }

    public void update() {
        if (!active || Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;
        Team team = Vars.player.team();
        if (team == null) return;
        CoreBlock.CoreBuild core = team.core();
        if (core == null) return;

        float[] intervals = {25f, 15f, 8f, 3f};
        float now = Time.time;
        if (now < nextTick) return;
        nextTick = now + intervals[speedLevel];

        // Unload Mode: strictly 1 unit per tick
        if (unloadMode) {
            final Item[] unloadItem = {null};
            if (core.items.get(Items.blastCompound) > 0) unloadItem[0] = Items.blastCompound;
            Groups.unit.each(u -> {
                if (u == null || u.dead() || u.team != team || u.isPlayer() || !u.type.flying) return;
                if (u.hasItem() && u.within(core, Vars.itemTransferRange)) {
                    Call.transferInventory(Vars.player, core);
                    return;
                }
            });
            return;
        }

        if (actionMode == 0) return;

        squad.clear();
        Groups.unit.each(u -> {
            if (u != null && !u.dead() && u.team == team && !u.isPlayer() && u.type.flying && u.isCommandable()) {
                squad.add(u);
            }
        });
        if (squad.size == 0) return;

        if (actionMode == 4) {
            // Gather: 10-tile ring around core
            float r = 10f * Vars.tilesize;
            for (int i = 0; i < squad.size; i++) {
                Unit u = squad.get(i);
                float ang = (360f * i / squad.size) * Mathf.degreesToRadians;
                tmpPos.set(core.x + Mathf.cos(ang) * r, core.y + Mathf.sin(ang) * r);
                tmpIds.clear();
                tmpIds.add(u.id);
                Call.commandUnits(Vars.player, tmpIds.toArray(), null, null, tmpPos, false, false);
            }
        } else if (actionMode == 3) {
            // Spin CCW around core (T1 20 tiles)
            spinAngle += 0.25f;
            float r = 20f * Vars.tilesize;
            for (int i = 0; i < squad.size; i++) {
                Unit u = squad.get(i);
                float ang = spinAngle + (Mathf.PI2 * i / squad.size);
                tmpPos.set(core.x + Mathf.cos(ang) * r, core.y + Mathf.sin(ang) * r);
                tmpIds.clear();
                tmpIds.add(u.id);
                Call.commandUnits(Vars.player, tmpIds.toArray(), null, null, tmpPos, false, false);
            }
        } else if (actionMode == 1) {
            // Auto Attack nearest enemy core
            Building enemyCore = Vars.state.teams.closestEnemyCore(core.x, core.y, team);
            if (enemyCore != null) {
                tmpIds.clear();
                for (int i = 0; i < squad.size; i++) {
                    tmpIds.add(squad.get(i).id);
                }
                Call.commandUnits(Vars.player, tmpIds.toArray(), null, enemyCore, null, false, false);
            }
        }
    }

    public void draw() {
        if (!active || actionMode != 4 || Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;
        Team team = Vars.player.team();
        if (team == null) return;
        CoreBlock.CoreBuild core = team.core();
        if (core == null) return;

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI);
        Draw.color(Color.cyan, 0.7f);
        Lines.stroke(1.4f);
        Lines.circle(core.x, core.y, 10f * Vars.tilesize);
        Draw.z(prevZ);
        Draw.reset();
    }
}
