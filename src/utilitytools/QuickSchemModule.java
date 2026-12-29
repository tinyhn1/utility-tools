package utilitytools;

import arc.struct.Seq;
import mindustry.Vars;
import mindustry.game.Schematic;
import mindustry.ui.dialogs.BaseDialog;

public class QuickSchemModule {
    private int currentGroup = 0; // 0..4 (groups 1..5)

    public void showDialog() {
        if (Vars.schematics == null) return;
        Seq<Schematic> all = Vars.schematics.all();

        BaseDialog d = new BaseDialog("Quick Schematics (Group " + (currentGroup + 1) + ")");
        d.cont.table(tabs -> {
            for (int g = 0; g < 5; g++) {
                final int gi = g;
                tabs.button(String.valueOf(g + 1), () -> {
                    currentGroup = gi;
                    d.hide();
                    showDialog();
                }).size(48f, 38f).pad(2f);
            }
        }).pad(4f).row();

        int start = currentGroup * 25;
        d.cont.table(grid -> {
            for (int i = 0; i < 25; i++) {
                int idx = start + i;
                if (idx < all.size) {
                    Schematic s = all.get(idx);
                    String label = s.name() == null ? "S" + (idx + 1) : s.name();
                    if (label.length() > 8) label = label.substring(0, 8);
                    grid.button(label, () -> {
                        if (Vars.control != null && Vars.control.input != null) {
                            Vars.control.input.useSchematic(s);
                        }
                        d.hide();
                    }).size(84f, 44f).pad(2f);
                } else {
                    grid.button("-", () -> {}).size(84f, 44f).pad(2f);
                }
                if ((i + 1) % 5 == 0) grid.row();
            }
        }).pad(4f).row();

        d.addCloseButton();
        d.show();
    }
}
