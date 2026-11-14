package com.dbbackup.gui;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;

/** Card container with anti-aliased rounded corners and a hairline border. */
public class RoundedPanel extends JPanel {

    private final int radius;
    private Color fill = Theme.SURFACE;
    private Color stroke = Theme.BORDER;

    public RoundedPanel(LayoutManager layout) {
        this(layout, Theme.RADIUS);
    }

    public RoundedPanel(LayoutManager layout, int radius) {
        super(layout);
        this.radius = radius;
        setOpaque(false);
        Theme.pad(this, Theme.PAD, Theme.PAD, Theme.PAD, Theme.PAD);
    }

    public RoundedPanel colors(Color fill, Color stroke) {
        this.fill = fill;
        this.stroke = stroke;
        repaint();
        return this;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Theme.antialias(g);
        g.setColor(fill);
        g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
        if (stroke != null) {
            g.setColor(stroke);
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
        }
        g.dispose();
        super.paintComponent(g0);
    }
}
