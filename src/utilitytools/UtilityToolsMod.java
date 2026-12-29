package utilitytools;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.TileChangeEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Team;
import mindustry.mod.Mod;
import mindustry.ui.Styles;

public class UtilityToolsMod extends Mod {
    public static boolean masterOn = true;
    public static boolean pathEnabled = false;

    private final PathRenderer pathRenderer = new PathRenderer();
    private final HudOverlayModule hudOverlay = new HudOverlayModule();
    private final AutoToolsModule autoTools = new AutoToolsModule();
    private final ArmyModule armyModule = new ArmyModule();
    private final AutoBombModule autoBomb = new AutoBombModule();
    private final QuickSchemModule quickSchem = new QuickSchemModule();

    private int lastTeamId = -1;
    private Table leftBar;
    private Table bottomBar;

    @Override
    public void init() {
        masterOn = Core.settings.getBool("ut_master_on", true);
        autoTools.loadSettings();

        Events.on(ClientLoadEvent.class, e -> {
            hudOverlay.init();
            buildHud();
        });

        Events.on(WorldLoadEvent.class, e -> {
            lastTeamId = -1;
            pathRenderer.clear();
            hudOverlay.onTeamChange();
            autoTools.clear();
            armyModule.clear();
            autoBomb.clear();
        });

        Events.on(BlockBuildEndEvent.class, e -> {
            if (masterOn && pathEnabled) pathRenderer.invalidate();
        });

        Events.on(TileChangeEvent.class, e -> {
            if (masterOn && pathEnabled) pathRenderer.invalidate();
        });

        Events.run(Trigger.update, this::updateAll);
        Events.run(Trigger.draw, this::drawAll);
    }

    private void checkTeamChange() {
        if (Vars.player == null) return;
        Team t = Vars.player.team();
        if (t == null) return;
        if (lastTeamId != -1 && t.id != lastTeamId) {
            pathRenderer.clear();
            hudOverlay.onTeamChange();
            autoTools.onTeamChange();
            armyModule.onTeamChange();
            autoBomb.onTeamChange();
        }
        lastTeamId = t.id;
    }

    private void updateAll() {
        if (Vars.state == null || !Vars.state.isGame()) return;
        checkTeamChange();

        if (!masterOn) return;
        if (pathEnabled) pathRenderer.update();
        hudOverlay.update();
        autoTools.update();
        autoBomb.update();
    }

    private void drawAll() {
        if (!masterOn || Vars.state == null || !Vars.state.isGame()) return;
        if (pathEnabled) pathRenderer.draw();
        hudOverlay.draw();
        autoTools.draw();
        autoBomb.draw();
    }

    private void buildHud() {
        if (Vars.ui == null || Vars.ui.hudGroup == null) return;

        // Top-left master wrench toggle
        Vars.ui.hudGroup.fill(cont -> {
            cont.top().left().marginTop(6f).marginLeft(6f);
            cont.button("UT", Styles.cleart, () -> {
                masterOn = !masterOn;
                Core.settings.put("ut_master_on", masterOn);
                if (leftBar != null) leftBar.visible = masterOn;
                if (bottomBar != null) bottomBar.visible = masterOn;
                if (!masterOn) {
                    pathRenderer.clear();
                    autoTools.releaseBuilders();
                }
            }).size(46f, 36f).update(b -> b.getLabel().setColor(masterOn ? Color.lime : Color.gray));
        });

        // Left tool bar
        leftBar = new Table();
        leftBar.left().marginLeft(4f);

        leftBar.button("PATH", Styles.cleart, () -> {
            pathEnabled = !pathEnabled;
            if (!pathEnabled) pathRenderer.clear();
        }).size(74f, 34f).update(b -> b.getLabel().setColor(pathEnabled ? Color.lime : Color.white)).row();

        leftBar.button("AUFil", Styles.cleart, () -> {
            autoTools.auFilOn = !autoTools.auFilOn;
        }).size(74f, 34f).update(b -> b.getLabel().setColor(autoTools.auFilOn ? Color.lime : Color.white)).row();

        leftBar.button("AFSet", Styles.cleart, autoTools::showAuFilSettingsDialog)
            .size(74f, 28f).row();

        leftBar.button("AUDrl", Styles.cleart, () -> {
            autoTools.auDrlOn = !autoTools.auDrlOn;
        }).size(74f, 34f).update(b -> b.getLabel().setColor(autoTools.auDrlOn ? Color.lime : Color.white)).row();

        leftBar.button("AUUpg", Styles.cleart, () -> {
            autoTools.auUpgOn = !autoTools.auUpgOn;
        }).size(74f, 34f).update(b -> b.getLabel().setColor(autoTools.auUpgOn ? Color.lime : Color.white)).row();

        leftBar.button("AURep", Styles.cleart, () -> {
            autoTools.setAuRepEnabled(!autoTools.auRepOn);
        }).size(74f, 34f).update(b -> b.getLabel().setColor(autoTools.auRepOn ? Color.lime : Color.white)).row();

        leftBar.button("RMode", Styles.cleart, autoTools::cycleAuRepMode)
            .size(74f, 28f).row();

        leftBar.button("ARMY", Styles.cleart, armyModule::showDialog)
            .size(74f, 34f).row();

        leftBar.button("BOMB", Styles.cleart, autoBomb::showDialog)
            .size(74f, 34f).update(b -> b.getLabel().setColor(autoBomb.active ? Color.lime : Color.white)).row();

        leftBar.button("QSCH", Styles.cleart, quickSchem::showDialog)
            .size(74f, 34f).row();

        leftBar.visible = masterOn;
        Vars.ui.hudGroup.fill(cont -> {
            cont.left().marginLeft(4f);
            cont.add(leftBar);
        });

        // Bottom HUD bar (HP, RNG, RES, CAM, TIME, SCM)
        bottomBar = new Table();
        bottomBar.bottom().marginBottom(4f);

        bottomBar.button("HP", Styles.cleart, () -> hudOverlay.hpOn = !hudOverlay.hpOn)
            .size(54f, 32f).update(b -> b.getLabel().setColor(hudOverlay.hpOn ? Color.lime : Color.white));

        bottomBar.button("RNG", Styles.cleart, () -> hudOverlay.rngOn = !hudOverlay.rngOn)
            .size(54f, 32f).update(b -> b.getLabel().setColor(hudOverlay.rngOn ? Color.lime : Color.white));

        bottomBar.button("RES", Styles.cleart, () -> hudOverlay.resOn = !hudOverlay.resOn)
            .size(54f, 32f).update(b -> b.getLabel().setColor(hudOverlay.resOn ? Color.lime : Color.white));

        bottomBar.button("CAM", Styles.cleart, () -> hudOverlay.camOn = !hudOverlay.camOn)
            .size(54f, 32f).update(b -> b.getLabel().setColor(hudOverlay.camOn ? Color.lime : Color.white));

        // TIME is SP/host only
        if (Vars.net == null || !Vars.net.client()) {
            bottomBar.button("TIME", Styles.cleart, hudOverlay::cycleTimeScale)
                .size(62f, 32f).update(b -> b.getLabel().setColor(hudOverlay.timeOn ? Color.lime : Color.white));
        }

        bottomBar.button("SCM", Styles.cleart, hudOverlay::toggleScm)
            .size(54f, 32f).update(b -> b.getLabel().setColor(hudOverlay.isScmExpanded() ? Color.lime : Color.white));

        bottomBar.visible = masterOn;
        Vars.ui.hudGroup.fill(cont -> {
            cont.bottom().marginBottom(4f);
            cont.add(bottomBar);
        });
    }
}
