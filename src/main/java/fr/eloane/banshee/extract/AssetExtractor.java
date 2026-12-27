package fr.eloane.banshee.extract;

import fr.eloane.banshee.boot.Disks;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Full extraction pipeline in Java: disk images → {@code <root>/extracted} ({@link AdfExtractor}) →
 * {@code <root>/assets} (all exporters, in dependency order).
 *
 * <p>Usage: {@code AssetExtractor [--root <dir>] [--skip-disks] [<disk.zip|disk.adf|directory>...]}
 * ({@code --skip-disks}: reuse an existing {@code <root>/extracted}; without disk arguments the disks are looked up
 * like at first launch, see {@link Disks#candidates}).
 */
public final class AssetExtractor {

    /** One exporter step. */
    public record Step(String name, Consumer<Ctx> run) {
    }

    /** Exporters in dependency order (sound_rates after export_all, enemies/extra layers after levels...). */
    public static final List<Step> STEPS = List.of(
            new Step("export_all", ExportAll::run),
            new Step("p60mod", P60Mod::run),
            new Step("export_levels", ExportLevels::run),
            new Step("export_cutscenes", ExportCutscenes::run),
            new Step("export_hud", ExportHud::run),
            new Step("export_enemies", ExportEnemies::run),
            new Step("sound_rates", SoundRates::run),
            new Step("export_hud_font", ExportHudFont::run),
            new Step("export_extra_layers", ExportExtraLayers::run),
            new Step("export_level_extras", ExportLevelExtras::run),
            new Step("export_menu_font", ExportMenuFont::run),
            new Step("player_shots", ExportPlayerShots::run));

    private AssetExtractor() {
    }

    /** Runs every exporter on {@code c}; {@code progress} receives (step index, step) before each one. */
    public static void exportAll(Ctx c, java.util.function.BiConsumer<Integer, Step> progress) {
        for (int i = 0; i < STEPS.size(); i++) {
            progress.accept(i, STEPS.get(i));
            STEPS.get(i).run().accept(c);
        }
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(".");
        boolean skipDisks = false;
        List<Path> disks = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--root" -> root = Path.of(args[++i]);
                case "--skip-disks" -> skipDisks = true;
                default -> disks.add(Path.of(args[i]));
            }
        }
        Ctx c = Ctx.ofRoot(root);
        long t0 = System.nanoTime();
        if (!skipDisks) {
            Disks d = Disks.find(disks.toArray(new Path[0]));     // same lookup as the kit's launcher
            if (d == null) {
                System.err.println("the four Banshee disks were not found (see gradle checkDisks)");
                System.exit(2);
            }
            List<fr.eloane.kit.adf.Adf> images = d.images();
            System.out.println("== disks -> " + c.extracted());
            if (new AdfExtractor(c.extracted(), System.out).extractAdfs(images) != 0) {
                System.err.println("some files could not be unpacked");
                System.exit(1);
            }
        }
        exportAll(c, (i, s) -> System.out.printf("== [%d/%d] %s%n", i + 1, STEPS.size(), s.name()));
        System.out.printf("done in %.1f s -> %s%n", (System.nanoTime() - t0) / 1e9, c.assets());
    }
}
