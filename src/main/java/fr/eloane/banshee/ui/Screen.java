package fr.eloane.banshee.ui;

import fr.eloane.kit.display.image.Painter;

/**
 * A screen driven by the {@link Shell}'s 50 Hz loop. All methods are called on the game-loop thread
 * (key events are queued by the shell and delivered before {@link #update()}).
 * Rendering is done into the logical 640x256 (hires PAL) framebuffer.
 */
public interface Screen {

    /** Services offered by the window to its screens. */
    interface Host {
        void setScreen(Screen next);

        void quit();
    }

    /** Called when the screen becomes current. */
    default void onShow() { }

    /** One PAL frame (1/50 s). */
    void update();

    /** Draws the current frame into the 640x256 logical framebuffer. */
    void render(Painter g);

    default void keyPressed(KeyEvent e) { }

    default void keyReleased(KeyEvent e) { }

    /** Called once when the application exits (release audio etc.). */
    default void dispose() { }
}
