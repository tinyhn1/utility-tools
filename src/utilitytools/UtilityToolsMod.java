package utilitytools;

import arc.Events;
import arc.graphics.Color;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.TileChangeEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.mod.Mod;
import mindustry.ui.Styles;

public class UtilityToolsMod extends Mod {
    public static boolean pathEnabled = false;
    private final PathRenderer pathRenderer = new PathRenderer();

    @Override
    public void init() {
        Events.on(ClientLoadEvent.class, e -> buildHudButton());
        Events.on(WorldLoadEvent.class, e -> pathRenderer.clear());
        Events.on(BlockBuildEndEvent.class, e -> {
            if (pathEnabled) pathRenderer.invalidate();
        });
        Events.on(TileChangeEvent.class, e -> {
            if (pathEnabled) pathRenderer.invalidate();
        });

        Events.run(Trigger.update, () -> {
            if (pathEnabled) {
                pathRenderer.update();
            }
        });

        Events.run(Trigger.draw, () -> {
            if (pathEnabled) {
                pathRenderer.draw();
            }
        });
    }

    private void buildHudButton() {
        if (Vars.ui == null || Vars.ui.hudGroup == null) return;

        Table t = new Table();
        t.left();
        t.marginLeft(6f);

        t.button("PATH", Styles.cleart, () -> {
            pathEnabled = !pathEnabled;
            if (!pathEnabled) {
                pathRenderer.clear();
            }
        }).size(78f, 36f).update(b -> {
            b.getLabel().setColor(pathEnabled ? Color.lime : Color.white);
        });

        Vars.ui.hudGroup.fill(cont -> {
            cont.left();
            cont.add(t).padLeft(6f);
        });
    }
}
