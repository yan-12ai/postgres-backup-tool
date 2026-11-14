package com.dbbackup.gui;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.Arrays;
import java.util.List;

/**
 * Single source of truth for the "dark industrial" look: every colour, font
 * and spacing value used by the GUI lives here.
 */
public final class Theme {

    // ---- palette
    public static final Color BG          = new Color(0x0D0F14);   // near-black window background
    public static final Color SURFACE     = new Color(0x151922);   // cards
    public static final Color SURFACE_2   = new Color(0x1C212C);   // inputs, raised elements
    public static final Color BORDER      = new Color(0x2A3142);
    public static final Color ACCENT      = new Color(0x00C8FF);   // electric cyan
    public static final Color ACCENT_DIM  = new Color(0x0A6F8C);
    public static final Color SUCCESS     = new Color(0x3DF5A7);   // mint green
    public static final Color ERROR       = new Color(0xFF4D6D);   // red-pink
    public static final Color WARN        = new Color(0xFFB547);
    public static final Color TEXT        = new Color(0xE6EAF2);
    public static final Color TEXT_MUTED  = new Color(0x8A93A6);
    public static final Color TEXT_FAINT  = new Color(0x5A6275);

    // ---- spacing / shape
    public static final int RADIUS = 12;
    public static final int RADIUS_SMALL = 8;
    public static final int GAP = 12;
    public static final int PAD = 16;

    // ---- fonts
    public static final Font FONT_UI;
    public static final Font FONT_UI_BOLD;
    public static final Font FONT_TITLE;
    public static final Font FONT_SECTION;
    public static final Font FONT_SMALL;
    public static final Font FONT_MONO;

    static {
        String ui = pick("Inter", "Segoe UI", "SF Pro Text", "Helvetica Neue", "Ubuntu", "DejaVu Sans", Font.SANS_SERIF);
        String mono = pick("JetBrains Mono", "Cascadia Mono", "Consolas", "Menlo", "DejaVu Sans Mono", Font.MONOSPACED);
        FONT_UI = new Font(ui, Font.PLAIN, 13);
        FONT_UI_BOLD = new Font(ui, Font.BOLD, 13);
        FONT_TITLE = new Font(ui, Font.BOLD, 20);
        FONT_SECTION = new Font(ui, Font.BOLD, 11);
        FONT_SMALL = new Font(ui, Font.PLAIN, 11);
        FONT_MONO = new Font(mono, Font.PLAIN, 12);
    }

    private Theme() { }

    private static String pick(String... candidates) {
        try {
            List<String> installed = Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String c : candidates) {
                if (installed.contains(c)) {
                    return c;
                }
            }
        } catch (RuntimeException ignored) {
            // headless or odd environment
        }
        return candidates[candidates.length - 1];
    }

    /** Global defaults for stock Swing components (dialogs, tooltips, scrollbars). */
    public static void installDefaults() {
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("OptionPane.messageFont", FONT_UI);
        UIManager.put("Button.font", FONT_UI);
        UIManager.put("ToolTip.background", SURFACE_2);
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ToolTip.border", BorderFactory.createLineBorder(BORDER));
        UIManager.put("ScrollBar.thumb", BORDER);
        UIManager.put("ScrollBar.track", SURFACE);
        UIManager.put("ScrollBar.width", 10);
    }

    public static void antialias(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    public static Color withAlpha(Color c, int alpha) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha);
    }

    // ---- component factories

    public static JLabel label(String text) {
        JLabel l = new JLabel(text);
        l.setFont(FONT_UI);
        l.setForeground(TEXT_MUTED);
        return l;
    }

    /** Small uppercase heading used above groups of fields. */
    public static JLabel sectionLabel(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setFont(FONT_SECTION);
        l.setForeground(ACCENT);
        return l;
    }

    public static JTextField textField(String value, int columns) {
        JTextField f = new JTextField(value, columns);
        styleInput(f);
        return f;
    }

    public static JPasswordField passwordField(int columns) {
        JPasswordField f = new JPasswordField(columns);
        styleInput(f);
        return f;
    }

    public static void styleInput(JTextField f) {
        f.setFont(FONT_UI);
        f.setBackground(SURFACE_2);
        f.setForeground(TEXT);
        f.setCaretColor(ACCENT);
        f.setSelectionColor(ACCENT_DIM);
        f.setSelectedTextColor(TEXT);
        f.setBorder(inputBorder(BORDER));
        f.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { f.setBorder(inputBorder(ACCENT)); }
            @Override public void focusLost(FocusEvent e) { f.setBorder(inputBorder(BORDER)); }
        });
    }

    private static Border inputBorder(Color line) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(line, 1),
                BorderFactory.createEmptyBorder(7, 10, 7, 10));
    }

    public static JCheckBox checkBox(String text, boolean selected) {
        JCheckBox c = new JCheckBox(text, selected);
        styleToggle(c);
        return c;
    }

    public static JRadioButton radio(String text, boolean selected) {
        JRadioButton r = new JRadioButton(text, selected);
        styleToggle(r);
        return r;
    }

    private static void styleToggle(javax.swing.AbstractButton b) {
        b.setFont(FONT_UI);
        b.setForeground(TEXT);
        b.setOpaque(false);
        b.setFocusPainted(false);
        b.setIcon(new ToggleIcon(b instanceof JRadioButton, false));
        b.setSelectedIcon(new ToggleIcon(b instanceof JRadioButton, true));
        b.setIconTextGap(8);
    }

    /** Slim dark scrollbars instead of the stock Metal ones. */
    public static void styleScrollBars(javax.swing.JScrollPane sp) {
        for (javax.swing.JScrollBar bar : new javax.swing.JScrollBar[]{sp.getVerticalScrollBar(), sp.getHorizontalScrollBar()}) {
            bar.setUI(new SlimScrollBarUI());
            bar.setBackground(BG);
            bar.setPreferredSize(bar.getOrientation() == javax.swing.JScrollBar.VERTICAL
                    ? new java.awt.Dimension(10, 0) : new java.awt.Dimension(0, 10));
        }
        sp.setCorner(javax.swing.ScrollPaneConstants.LOWER_RIGHT_CORNER, new javax.swing.JPanel() {{ setBackground(BG); }});
    }

    private static final class SlimScrollBarUI extends javax.swing.plaf.basic.BasicScrollBarUI {
        @Override protected void configureScrollBarColors() {
            thumbColor = BORDER;
            trackColor = BG;
        }
        @Override protected javax.swing.JButton createDecreaseButton(int o) { return zeroButton(); }
        @Override protected javax.swing.JButton createIncreaseButton(int o) { return zeroButton(); }
        private static javax.swing.JButton zeroButton() {
            javax.swing.JButton b = new javax.swing.JButton();
            b.setPreferredSize(new java.awt.Dimension(0, 0));
            return b;
        }
        @Override protected void paintTrack(java.awt.Graphics g, JComponent c, java.awt.Rectangle r) {
            g.setColor(BG);
            g.fillRect(r.x, r.y, r.width, r.height);
        }
        @Override protected void paintThumb(java.awt.Graphics g0, JComponent c, java.awt.Rectangle r) {
            if (r.isEmpty()) return;
            Graphics2D g = (Graphics2D) g0.create();
            antialias(g);
            g.setColor(isDragging ? ACCENT_DIM : BORDER);
            g.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
            g.dispose();
        }
    }

    public static void pad(JComponent c, int top, int left, int bottom, int right) {
        c.setBorder(BorderFactory.createEmptyBorder(top, left, bottom, right));
    }

    /** Custom-painted check box / radio icon matching the palette. */
    private static final class ToggleIcon implements javax.swing.Icon {
        private final boolean round;
        private final boolean on;

        ToggleIcon(boolean round, boolean on) {
            this.round = round;
            this.on = on;
        }

        @Override
        public void paintIcon(java.awt.Component c, java.awt.Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            antialias(g);
            int s = 16;
            g.setColor(on ? withAlpha(ACCENT, 40) : SURFACE_2);
            if (round) g.fillOval(x, y, s, s); else g.fillRoundRect(x, y, s, s, 5, 5);
            g.setColor(on ? ACCENT : BORDER);
            g.setStroke(new java.awt.BasicStroke(1.4f));
            if (round) g.drawOval(x, y, s - 1, s - 1); else g.drawRoundRect(x, y, s - 1, s - 1, 5, 5);
            if (on) {
                g.setColor(ACCENT);
                if (round) {
                    g.fillOval(x + 4, y + 4, s - 8, s - 8);
                } else {
                    g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                    g.drawPolyline(new int[]{x + 4, x + 7, x + 12}, new int[]{y + 8, y + 11, y + 5}, 3);
                }
            }
            g.dispose();
        }

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
    }
}
