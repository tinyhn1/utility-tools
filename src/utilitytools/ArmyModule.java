package utilitytools;

import arc.math.geom.Vec2;
import arc.struct.IntSeq;
import arc.struct.Seq;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitFactory;

public class ArmyModule {
    public boolean factoryMode = false;
    private final Seq<Building> selectedFactories = new Seq<>();
    private final IntSeq tmpIds = new IntSeq();

    public void onTeamChange() {
        selectedFactories.clear();
    }

    public void clear() {
        selectedFactories.clear();
    }

    public void toggleMode() {
        factoryMode = !factoryMode;
        if (Vars.ui != null) {
            Vars.ui.showInfoToast("ARMY Mode: " + (factoryMode ? "Factory" : "Unit"), 1.5f);
        }
    }

    public void showDialog() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null || Vars.player.team() == null) return;
        Team team = Vars.player.team();

        BaseDialog d = new BaseDialog("ARMY Manager");
        d.cont.button("Mode: " + (factoryMode ? "Factory" : "Unit"), () -> {
            toggleMode();
            d.hide();
            showDialog();
        }).size(220f, 42f).pad(6f).row();

        // Count live units
        int[] totalUnits = {0};
        Groups.unit.each(u -> {
            if (u != null && !u.dead() && u.team == team && !u.isPlayer()) totalUnits[0]++;
        });
        d.cont.add("Team Units: " + totalUnits[0]).pad(4f).row();

        // Factories & Reconstructors bulk command targets (b.commandPos + Call.commandBuilding)
        Seq<Building> factories = new Seq<>();
        Groups.build.each(b -> {
            if (b == null || b.dead() || b.team != team) return;
            if (b instanceof UnitFactory.UnitFactoryBuild
                || b instanceof Reconstructor.ReconstructorBuild
                || b instanceof UnitAssembler.UnitAssemblerBuild) {
                factories.add(b);
            }
        });
        d.cont.add("Factories & Reconstructors: " + factories.size).pad(4f).row();

        d.cont.table(row -> {
            row.button("All → Here", () -> {
                applyFactoryCommandPos(factories, new Vec2(Vars.player.x, Vars.player.y));
                d.hide();
            }).size(140f, 42f).pad(4f);
            row.button("Clear Targets", () -> {
                applyFactoryCommandPos(factories, null);
                d.hide();
            }).size(140f, 42f).pad(4f);
        }).row();

        d.cont.button("Select All Units → Here", () -> {
            tmpIds.clear();
            Groups.unit.each(u -> {
                if (u != null && !u.dead() && u.team == team && !u.isPlayer() && u.isCommandable()) {
                    tmpIds.add(u.id);
                }
            });
            if (tmpIds.size > 0) {
                Call.commandUnits(Vars.player, tmpIds.toArray(), null, null, new Vec2(Vars.player.x, Vars.player.y), false, false);
                if (Vars.ui != null) Vars.ui.showInfoToast("Commanded " + tmpIds.size + " units", 1.5f);
            }
            d.hide();
        }).size(288f, 42f).pad(6f).row();

        d.addCloseButton();
        d.show();
    }

    public int applyFactoryCommandPos(Seq<Building> builds, Vec2 posVec) {
        if (builds == null || builds.size == 0 || Vars.player == null) return 0;
        tmpIds.clear();
        int count = 0;

        for (int i = 0; i < builds.size; i++) {
            Building b = builds.get(i);
            if (b == null || b.dead()) continue;
            if (b instanceof UnitFactory.UnitFactoryBuild uf) {
                uf.commandPos = posVec == null ? null : posVec.cpy();
                tmpIds.add(b.id);
                count++;
            } else if (b instanceof Reconstructor.ReconstructorBuild rc) {
                rc.commandPos = posVec == null ? null : posVec.cpy();
                tmpIds.add(b.id);
                count++;
            } else if (b instanceof UnitAssembler.UnitAssemblerBuild ua) {
                ua.commandPos = posVec == null ? null : posVec.cpy();
                tmpIds.add(b.id);
                count++;
            }
        }

        if (tmpIds.size > 0 && Vars.net != null && Vars.net.client()) {
            Call.commandBuilding(Vars.player, tmpIds.toArray(), posVec);
        }
        if (Vars.ui != null) {
            Vars.ui.showInfoToast((posVec == null ? "Cleared " : "Set ") + count + " factory targets", 1.5f);
        }
        return count;
    }
}
