package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Picture;

import fr.eloane.kit.display.image.Painter;

import java.util.function.Consumer;

/**
 * High-score name entry.
 * <pre>
 * Page (title picture, palette 1): "Congratulations, Player one/two. You have entered" (y 15),
 *   "the Hall of Fame. Please enter your name" (y 40), Clr (x 22), Del (x 100), OK (x 580) at y 195,
 *   the name (max 15 chars) centred at y 225.
 * Letter grid: 15 columns x 5 rows, x = 38 + 40 col (centred), y = 70 + 25 row;
 *   row 5 = Clr / Del / OK at columns 0 / 2 / 14 (the cursor snaps to them).
 * Cursor: a sprite under the letter (5 lines, 22 below its top); joystick / mouse of the player; a
 *   held direction moves at once then every 7 frames; columns wrap 0..14, rows 0..5.
 * Fire: letter -> appended (the 15th position is overwritten when full), Clr -> empty name,
 *   Del -> remove the last letter, OK -> done. Keyboard: typed letters (Shift = second table),
 *   Backspace = Del, Del = Clr, Return = OK.
 * </pre>
 * Approximated: the cursor sprite's exact shape/colours (drawn as a cream underline).
 */
final class NameEntryScreen implements Screen {

    private static final String[] GRID = {
        "ABCDEFGHIJKLMNO",
        "PQRSTUVWXYZ\"\u009c$ ",
        "abcdefghijklmno",
        "pqrstuvwxyz+~=!",
        ".,':?*%\u0082\u008a\u0085\u008b\u0081\u0084\u0094á"};
    private static final int COLS = 15, ROWS = 6, LAST_ROW = 5;

    private final TitleScreen title;
    private final AmigaFont font;
    private final boolean player2;
    private final Consumer<String> onDone;
    private final IndexedFrame frame = new IndexedFrame(Shell.WIDTH, Shell.HEIGHT);
    private final IndexedFrame background;
    private final Picture rgb = new Picture(Shell.WIDTH, Shell.HEIGHT, true);
    private final int[] base, pal = new int[256];
    private final StringBuilder name = new StringBuilder();
    private int col, row, fadeFrame;
    private int hDelay, vDelay;
    private boolean left, right, up, down, fire, done;
    private boolean fireDown;

    NameEntryScreen(TitleScreen title, boolean player2, Consumer<String> onDone) {
        this.title = title;
        this.font = title.font();
        this.player2 = player2;
        this.onDone = onDone;
        this.background = title.titlePicture();
        this.base = title.palette1();
        java.util.Arrays.fill(pal, Pal.BLUE);
        redraw();
    }

    private void redraw() {
        frame.copyFrom(background);
        AmigaText t = title.text();
        AmigaText.Language l = title.language();
        String congrats = player2 ? "Congratulations, Player two. You have entered" : "Congratulations, Player one. You have entered";
        font.drawAligned(frame, t.tr(congrats, l), 0, 15, 0);
        font.drawAligned(frame, t.tr("the Hall of Fame. Please enter your name", l), 0, 40, 0);
        font.drawAligned(frame, t.tr("Clr", l), 22, 195, 0);
        font.drawAligned(frame, t.tr("Del", l), 100, 195, 0);
        font.drawAligned(frame, t.tr("OK", l), 580, 195, 0);
        for (int r = 0; r < GRID.length; r++) {
            for (int c = 0; c < COLS; c++) {
                String ch = GRID[r].substring(c, c + 1);
                font.draw(frame, ch, 38 + 40 * c - font.width(ch) / 2, 70 + 25 * r, 0);
            }
        }
        if (name.length() > 0) font.drawAligned(frame, name.toString(), 0, 225, 0);
    }

    // ---- input ----------------------------------------------------------------------------------

    private void moveCursor() {
        if (vDelay > 0) vDelay--;
        if (hDelay > 0) hDelay--;
        if (vDelay == 0) {
            if (down) { row++; vDelay = 7; }
            if (up) { row--; vDelay = 7; }
        }
        if (hDelay == 0) {
            if (right) { col++; hDelay = 7; }
            if (left) { col--; hDelay = 7; }
        }
        if (col < 0) col = COLS - 1;
        if (col >= COLS) col = 0;
        if (row < 0) row = LAST_ROW;
        if (row > LAST_ROW) row = 0;
        if (row == LAST_ROW) col = col <= 0 ? 0 : col <= 2 ? 2 : COLS - 1;
    }

    private void select() {
        if (row != LAST_ROW) {
            type(GRID[row].charAt(col));
        } else if (col == 0) {
            name.setLength(0);                                   // Clr
        } else if (col == 2) {
            if (name.length() > 0) name.setLength(name.length() - 1);   // Del
        } else {
            finish();                                            // OK
            return;
        }
        redraw();
    }

    private void type(char c) {
        if (name.length() >= 15) name.setLength(14);
        name.append(c);
    }

    private void finish() {
        if (done) return;
        done = true;
        onDone.accept(name.toString());
    }

    @Override
    public void update() {
        if (fadeFrame < 17) {                                    // fade in from blue
            int t = 256 - fadeFrame * 16;
            for (int i = 0; i < 256; i++) pal[i] = Pal.mix(Pal.BLUE, base[i], t);
            fadeFrame++;
            fire = false;
            return;
        }
        System.arraycopy(base, 0, pal, 0, 256);
        moveCursor();
        if (fire && !done) select();
        fire = false;
    }

    @Override
    public void render(Painter g) {
        frame.toRgb(rgb, pal, null, 0, 0);
        if (fadeFrame >= 17 && !done) {
            int x = 38 + 40 * col, y = 70 + 25 * row + 22;
            Painter gg = rgb.createGraphics();
            gg.setColor(0xff000000 | Pal.FONT_GOLD[6]);
            gg.fillRect(x - 14, y, 32, 3);
            gg.dispose();
        }
        g.drawImage(rgb, 0, 0);
    }

    @Override
    public void keyPressed(KeyEvent e) {
        int k = e.getKeyCode();
        switch (k) {
            case KeyEvent.VK_LEFT -> { left = true; hDelay = 0; }
            case KeyEvent.VK_RIGHT -> { right = true; hDelay = 0; }
            case KeyEvent.VK_UP -> { up = true; vDelay = 0; }
            case KeyEvent.VK_DOWN -> { down = true; vDelay = 0; }
            case KeyEvent.VK_CONTROL, KeyEvent.VK_SPACE -> {
                if (!fireDown) fire = true;                     // edge only (waits for a release)
                fireDown = true;
            }
            case KeyEvent.VK_ENTER -> { if (fadeFrame >= 17) finish(); }
            case KeyEvent.VK_BACK_SPACE -> { if (name.length() > 0) { name.setLength(name.length() - 1); redraw(); } }
            case KeyEvent.VK_DELETE -> { name.setLength(0); redraw(); }
            default -> {
                char c = gameChar(e.getKeyChar());
                if (c != 0 && fadeFrame >= 17 && !done) { type(c); redraw(); }
            }
        }
    }

    @Override
    public void keyReleased(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.VK_LEFT -> left = false;
            case KeyEvent.VK_RIGHT -> right = false;
            case KeyEvent.VK_UP -> up = false;
            case KeyEvent.VK_DOWN -> down = false;
            case KeyEvent.VK_CONTROL, KeyEvent.VK_SPACE -> fireDown = false;
            default -> { }
        }
    }

    /** Characters accepted from the keyboard (tables), in the game encoding. */
    static char gameChar(char c) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) return c;
        return switch (c) {
            case '.', ',', '\'', ':', ';', '!', '*', '%', '?' -> c;
            case 'æ' -> '+';
            case 'ø' -> '~';
            case 'å' -> '=';
            case 'Æ' -> '"';
            case 'Ø' -> '\u009c';
            case 'Å' -> '$';
            case 'é' -> '\u0082';
            case 'è' -> '\u008a';
            case 'à' -> '\u0085';
            case 'ï' -> '\u008b';
            case 'ü' -> '\u0081';
            case 'ä' -> '\u0084';
            case 'ö' -> '\u0094';
            case 'ß' -> 'á';
            default -> 0;
        };
    }

    /** Copy of the page as shown (TitleScreen keeps it on screen afterwards). */
    IndexedFrame page() {
        IndexedFrame f = new IndexedFrame(frame.width, frame.height);
        f.copyFrom(frame);
        return f;
    }

    /** Test hook. */
    Picture renderToImage() {
        Picture img = new Picture(Shell.WIDTH, Shell.HEIGHT, true);
        Painter g = img.createGraphics();
        render(g);
        g.dispose();
        return img;
    }
}
