package com.dbbackup.gui;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.util.Logger;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Main window: header, shared connection form, three tabs (Backup, Restore,
 * About), and a progress bar + live log at the bottom.
 * <p>
 * All database work runs on {@link javax.swing.SwingWorker} threads; this
 * class only ever touches components on the EDT.
 */
public class AppWindow extends JFrame {

    private final ConnectionPanel connectionPanel = new ConnectionPanel();
    private final ProgressBar progressBar = new ProgressBar();
    private final LogPanel logPanel = new LogPanel();
    private final Map<String, RoundedButton> tabs = new LinkedHashMap<>();
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private int busyCount;

    public AppWindow() {
        super("PostgreSQL Backup Tool");
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        getContentPane().setBackground(Theme.BG);

        JPanel root = new JPanel(new BorderLayout(0, Theme.GAP));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        // ---- top: header + connection + tab strip
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(header());
        top.add(Box.createVerticalStrut(14));
        top.add(connectionPanel);
        top.add(Box.createVerticalStrut(14));
        top.add(tabStrip());
        for (java.awt.Component c : top.getComponents()) {
            ((javax.swing.JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
        }

        // ---- centre: tab content
        cardPanel.setOpaque(false);
        cardPanel.add(new BackupPanel(this), "Backup");
        cardPanel.add(new RestorePanel(this), "Restore");
        cardPanel.add(new AboutPanel(), "About");

        JPanel upper = new JPanel(new BorderLayout(0, 10));
        upper.setOpaque(false);
        upper.add(top, BorderLayout.NORTH);
        upper.add(cardPanel, BorderLayout.CENTER);

        // ---- bottom: progress + log
        JPanel lower = new JPanel(new BorderLayout(0, 10));
        lower.setOpaque(false);
        lower.add(progressBar, BorderLayout.NORTH);
        lower.add(logPanel, BorderLayout.CENTER);

        lower.setMinimumSize(new Dimension(0, 170));
        lower.setPreferredSize(new Dimension(0, 250));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, upper, lower);
        split.setOpaque(false);
        split.setResizeWeight(0.62);
        split.setDividerSize(10);
        split.setContinuousLayout(true);
        split.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    @Override
                    public void paint(Graphics g) {
                        g.setColor(Theme.BG);
                        g.fillRect(0, 0, getWidth(), getHeight());
                    }
                };
            }
        });
        split.setBorder(BorderFactory.createEmptyBorder());   // after setUI, which installs a default border
        root.add(split, BorderLayout.CENTER);

        setContentPane(root);
        selectTab("Backup");

        Logger.addListener(logPanel);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (busyCount > 0) {
                    int r = JOptionPane.showConfirmDialog(AppWindow.this,
                            "An operation is still running. Quit anyway?", "Quit",
                            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                    if (r != JOptionPane.YES_OPTION) return;
                }
                Logger.removeListener(logPanel);
                dispose();
                System.exit(0);
            }
        });

        setMinimumSize(new Dimension(820, 700));
        int screenH = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
        setSize(1000, Math.min(1000, screenH - 20));
        setLocationRelativeTo(null);
        Logger.info("Ready. Enter connection details and press Test connection.");
    }

    private JPanel header() {
        JPanel h = new JPanel(new BorderLayout());
        h.setOpaque(false);
        JLabel title = new JLabel("PostgreSQL Backup Tool");
        title.setFont(Theme.FONT_TITLE);
        title.setForeground(Theme.TEXT);
        JLabel sub = new JLabel("Schema discovery · SQL / CSV export · transactional restore");
        sub.setFont(Theme.FONT_UI);
        sub.setForeground(Theme.TEXT_MUTED);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(title);
        text.add(Box.createVerticalStrut(2));
        text.add(sub);
        h.add(text, BorderLayout.WEST);
        JLabel badge = new JLabel("JDBC · Java 17");
        badge.setFont(Theme.FONT_SMALL);
        badge.setForeground(Theme.ACCENT);
        badge.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 4));
        h.add(badge, BorderLayout.EAST);
        h.setMaximumSize(new Dimension(Integer.MAX_VALUE, h.getPreferredSize().height));
        return h;
    }

    private JPanel tabStrip() {
        JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        strip.setOpaque(false);
        strip.setBorder(BorderFactory.createEmptyBorder(0, -6, 0, 0));
        for (String name : new String[]{"Backup", "Restore", "About"}) {
            RoundedButton b = new RoundedButton(name, RoundedButton.Style.TAB);
            b.addActionListener(e -> selectTab(name));
            tabs.put(name, b);
            strip.add(b);
        }
        strip.setMaximumSize(new Dimension(Integer.MAX_VALUE, strip.getPreferredSize().height));
        return strip;
    }

    public void selectTab(String name) {
        cards.show(cardPanel, name);
        tabs.forEach((n, b) -> b.setActive(n.equals(name)));
    }

    // ---------------------------------------------------------------- services for panels

    /** Validated connection settings, or {@code null} after showing an error. */
    public DatabaseConfig requireConnection() {
        try {
            return connectionPanel.buildConfig();
        } catch (IllegalArgumentException ex) {
            showError("Connection settings", ex.getMessage());
            return null;
        }
    }

    public ProgressBar progress() {
        return progressBar;
    }

    /** Locks the connection form while any operation is running. */
    public void setBusy(boolean busy) {
        busyCount = Math.max(0, busyCount + (busy ? 1 : -1));
        connectionPanel.setFormEnabled(busyCount == 0);
    }

    public void showError(String title, String message) {
        Logger.error(message);
        JOptionPane.showMessageDialog(this, message, title, JOptionPane.ERROR_MESSAGE);
    }

    /** Creates and shows the window on the EDT. */
    public static void launch() {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (Exception ignored) {
                // default LAF is fine
            }
            Theme.installDefaults();
            Logger.setConsoleEnabled(true);
            new AppWindow().setVisible(true);
        });
    }
}
