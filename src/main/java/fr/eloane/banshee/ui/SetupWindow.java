package fr.eloane.banshee.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Small window shown while the game data is built on first launch (the jpackage launcher has no console).
 * {@link #log()} is a PrintStream: each line goes to the console and to the window; lines {@code "== [i/n] ..."}
 * advance the progress bar.
 */
public final class SetupWindow {

    private final JFrame frame = new JFrame("Banshee");
    private final JLabel line = new JLabel("Preparing the game data...");
    private final JProgressBar bar = new JProgressBar(0, 14);
    private final PrintStream log;

    public SetupWindow(PrintStream console) {
        JPanel box = new JPanel(new BorderLayout(8, 8));
        box.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        box.add(new JLabel("First launch: building the game data from the disks"), BorderLayout.NORTH);
        box.add(line, BorderLayout.CENTER);
        box.add(bar, BorderLayout.SOUTH);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.add(box, BorderLayout.CENTER);
        frame.setMinimumSize(new Dimension(520, 130));
        frame.pack();
        frame.setLocationRelativeTo(null);
        log = new PrintStream(new OutputStream() {
            private final StringBuilder sb = new StringBuilder();

            @Override
            public void write(int b) {
                if (b == '\n') {
                    String s = sb.toString().strip();
                    sb.setLength(0);
                    if (!s.isEmpty()) {
                        console.println(s);
                        show(s);
                    }
                } else if (b != '\r') {
                    sb.append((char) b);
                }
            }
        }, true, StandardCharsets.ISO_8859_1);
    }

    public void open() {
        SwingUtilities.invokeLater(() -> frame.setVisible(true));
    }

    public PrintStream log() {
        return log;
    }

    private void show(String s) {
        int step = -1;
        if (s.startsWith("== disks")) {
            step = 1;
        } else if (s.matches("== \\[\\d+/\\d+].*")) {
            step = 1 + Integer.parseInt(s.substring(4, s.indexOf('/')));
        }
        int st = step;
        String text = s.length() > 90 ? s.substring(0, 87) + "..." : s;
        SwingUtilities.invokeLater(() -> {
            line.setText(text);
            if (st >= 0) {
                bar.setValue(st);
            }
        });
    }

    public void close() {
        SwingUtilities.invokeLater(frame::dispose);
    }

    /** Error dialog (also printed on stderr). */
    public static void error(String msg) {
        System.err.println(msg);
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            JOptionPane.showMessageDialog(null, msg, "Banshee", JOptionPane.ERROR_MESSAGE);
        }
    }
}
