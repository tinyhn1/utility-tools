package utilitytools;

import arc.Core;
import arc.func.Cons;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.IntIntMap;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.BaseTurret;
import mindustry.world.blocks.storage.CoreBlock;

public class HudOverlayModule {
    public boolean hpOn = false;
    public boolean rngOn = false;
    public boolean resOn = false;
    public boolean camOn = false;
    public boolean timeOn = false;
    public float timeScale = 1f;
    private boolean scmExpanded = true;

    private float camMinX, camMaxX, camMinY, camMaxY;
    private boolean hasCam;
    private Team playerTeam;

    private final IntIntMap prevItems = new IntIntMap();
    private final IntIntMap itemRates = new IntIntMap();
    private float lastResUpdate = -9999f;
    private Table resTable;
    private Label resLabel;
    private final StringBuilder resSb = new StringBuilder(256);

    private final Cons<Unit> drawUnitHpCons = this::drawUnitHp;
    private final Cons<Building> drawBuildOverlayCons = this::drawBuildOverlay;

    public void init() {
        if (scmExpanded) {
            Vars.maxSchematicSize = 256;
        }
        buildResHud();
        applyTimeScale();
    }

    public void onTeamChange() {
        prevItems.clear();
        itemRates.clear();
        lastResUpdate = -9999f;
    }

    public void clear() {
        onTeamChange();
        if (timeOn) {
            timeOn = false;
            timeScale = 1f;
            applyTimeScale();
        }
    }

    public void cycleTimeScale() {
        if (Vars.net != null && Vars.net.client()) {
            timeOn = false;
            timeScale = 1f;
            return;
        }
        if (!timeOn) {
            timeOn = true;
            timeScale = 2f;
        } else if (timeScale == 2f) {
            timeScale = 4f;
        } else if (timeScale == 4f) {
            timeScale = 0.5f;
        } else if (timeScale == 0.5f) {
            timeScale = 0.25f;
        } else {
            timeOn = false;
            timeScale = 1f;
        }
        applyTimeScale();
    }

    public void applyTimeScale() {
        if (Vars.net != null && Vars.net.client()) {
            Time.setDeltaProvider(() -> Math.min(Core.graphics.getDeltaTime() * 60f, 3f));
            return;
        }
        final float s = timeOn ? timeScale : 1f;
        Time.setDeltaProvider(() -> Math.min(Core.graphics.getDeltaTime() * 60f * s, 3f * Math.max(1f, s)));
    }

    public void toggleScm() {
        scmExpanded = !scmExpanded;
        Vars.maxSchematicSize = scmExpanded ? 256 : 32;
        if (Vars.ui != null) {
            Vars.ui.showInfoToast("Max schematic size: " + Vars.maxSchematicSize, 2f);
        }
    }

    public boolean isScmExpanded() {
        return scmExpanded;
    }

    public void update() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;

        if (camOn && Vars.renderer != null) {
            Vars.renderer.minZoom = 0.2f;
            Vars.renderer.maxZoom = 12f;
        }

        if (resTable != null) {
            resTable.visible = resOn && (Vars.ui != null && Vars.ui.hudfrag != null && Vars.ui.hudfrag.shown);
        }
        if (resOn && Time.time - lastResUpdate >= 60f) {
            lastResUpdate = Time.time;
            updateResText();
        }
    }

    private void buildResHud() {
        if (Vars.ui == null || Vars.ui.hudGroup == null) return;
        resTable = new Table();
        resTable.top().right();
        resTable.margin(8f);
        resLabel = new Label("");
        resLabel.setFontScale(0.85f);
        resTable.table(inner -> {
            inner.setColor(0f, 0f, 0f, 0.55f);
            inner.add(resLabel).pad(6f).left();
        });
        resTable.visible = false;
        Vars.ui.hudGroup.fill(cont -> {
            cont.top().right().marginTop(56f).marginRight(8f);
            cont.add(resTable);
        });
    }

    private void updateResText() {
        if (resLabel == null || Vars.player == null || Vars.player.team() == null) return;
        CoreBlock.CoreBuild core = Vars.player.team().core();
        if (core == null || core.items == null) {
            resLabel.setText("No core");
            return;
        }

        resSb.setLength(0);
        resSb.append("[gold]RES/s[]\n");
        int shown = 0;
        for (int i = 0; i < Vars.content.items().size; i++) {
            Item item = Vars.content.items().get(i);
            if (item == null) continue;
            int cur = core.items.get(item);
            int prev = prevItems.get(item.id, cur);
            int rate = cur - prev;
            prevItems.put(item.id, cur);
            itemRates.put(item.id, rate);
            if (cur > 0 || rate != 0) {
                resSb.append(item.emoji()).append(' ').append(cur);
                if (rate > 0) {
                    resSb.append(" [lime]+").append(rate).append("[]");
                } else if (rate < 0) {
                    resSb.append(" [scarlet]").append(rate).append("[]");
                }
                resSb.append('\n');
                shown++;
                if (shown >= 12) break;
            }
        }
        if (shown == 0) {
            resSb.append("Empty");
        }
        resLabel.setText(resSb.toString());
    }

    public void draw() {
        if (!hpOn && !rngOn) return;
        if (Vars.state == null || !Vars.state.isGame() || Vars.world == null || Vars.player == null) return;

        playerTeam = Vars.player.team();
        if (playerTeam == null) return;

        hasCam = (Core.camera != null);
        if (hasCam) {
            float hw = Core.camera.width * 0.5f + 64f;
            float hh = Core.camera.height * 0.5f + 64f;
            camMinX = Core.camera.position.x - hw;
            camMaxX = Core.camera.position.x + hw;
            camMinY = Core.camera.position.y - hh;
            camMaxY = Core.camera.position.y + hh;
        }

        float prevZ = Draw.z();
        Draw.z(Layer.overlayUI);

        if (hpOn) {
            Groups.unit.each(drawUnitHpCons);
        }

        if (hpOn || rngOn) {
            Groups.build.each(drawBuildOverlayCons);
        }

        // Dashed red wave drop-zone circles when RNG is ON
        if (rngOn && Vars.spawner != null && Vars.state.rules != null) {
            float dropR = Vars.state.rules.dropZoneRadius;
            if (dropR > 1f) {
                Seq<Tile> spawns = Vars.spawner.getSpawns();
                if (spawns != null) {
                    Draw.color(Color.valueOf("ff4d4d"), 0.8f);
                    Lines.stroke(1.4f);
                    for (int i = 0; i < spawns.size; i++) {
                        Tile sp = spawns.get(i);
                        if (sp == null) continue;
                        float sx = sp.worldx(), sy = sp.worldy();
                        if (circleVisible(sx, sy, dropR)) {
                            Lines.dashCircle(sx, sy, dropR);
                        }
                    }
                }
            }
        }

        Draw.z(prevZ);
        Draw.reset();
    }

    private boolean pointVisible(float x, float y) {
        return !hasCam || (x >= camMinX && x <= camMaxX && y >= camMinY && y <= camMaxY);
    }

    private boolean circleVisible(float x, float y, float r) {
        return !hasCam || (x + r >= camMinX && x - r <= camMaxX && y + r >= camMinY && y - r <= camMaxY);
    }

    private void drawUnitHp(Unit u) {
        if (u == null || u.dead() || u.maxHealth <= 0f) return;
        if (!pointVisible(u.x, u.y)) return;

        float frac = Mathf.clamp(u.health / u.maxHealth);
        if (frac >= 0.999f && u.team == playerTeam) return;

        float w = Math.max(10f, u.hitSize * 1.4f);
        float h = 2.2f;
        float bx = u.x;
        float by = u.y + u.hitSize * 0.7f + 4f;

        Draw.color(Color.black, 0.65f);
        Fill.rect(bx, by, w + 1.5f, h + 1.5f);
        Draw.color(u.team == playerTeam ? Color.lime : Color.scarlet, 0.92f);
        Fill.rect(bx - w * (1f - frac) * 0.5f, by, w * frac, h);
    }

    private void drawBuildOverlay(Building b) {
        if (b == null || b.team == null || b.dead()) return;
        if (hpOn && b.maxHealth > 0f && b.health < b.maxHealth && pointVisible(b.x, b.y)) {
            float frac = Mathf.clamp(b.health / b.maxHealth);
            float w = b.block.size * Vars.tilesize * 0.85f;
            float h = 2.2f;
            float by = b.y + b.block.size * Vars.tilesize * 0.5f + 2f;
            Draw.color(Color.black, 0.65f);
            Fill.rect(b.x, by, w + 1.5f, h + 1.5f);
            Draw.color(b.team == playerTeam ? Color.lime : Color.orange, 0.9f);
            Fill.rect(b.x - w * (1f - frac) * 0.5f, by, w * frac, h);
        }

        if (rngOn && b.team != playerTeam && b instanceof BaseTurret.BaseTurretBuild tb && b.block instanceof BaseTurret bt) {
            float r = bt.range;
            if (r > 1f && circleVisible(tb.x, tb.y, r)) {
                Draw.color(b.team.color, 0.45f);
                Lines.stroke(1f);
                Lines.circle(tb.x, tb.y, r);
            }
        }
    }
}
