package com.dbbackup.gui;

import javax.swing.JButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Flat rounded button with hover / pressed / disabled states. */
public class RoundedButton extends JButton {

    public enum Style { PRIMARY, SECONDARY, DANGER, TAB }

    private Style style;
    private boolean hover;
    private boolean pressed;
    private boolean active;   // for TAB style

    public RoundedButton(String text, Style style) {
        super(text);
        this.style = style;
        setFont(Theme.FONT_UI_BOLD);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; pressed = false; repaint(); }
            @Override public void mousePressed(MouseEvent e) { pressed = true; repaint(); }
            @Override public void mouseReleased(MouseEvent e) { pressed = false; repaint(); }
        });
    }

    public void setActive(boolean active) {
        this.active = active;
        repaint();
    }

    public void setStyle(Style style) {
        this.style = style;
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int w = fm.stringWidth(getText()) + (style == Style.TAB ? 32 : 40);
        return new Dimension(Math.max(w, 90), style == Style.TAB ? 34 : 38);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Theme.antialias(g);
        int w = getWidth();
        int h = getHeight();
        boolean enabled = isEnabled();

        Color fill;
        Color text;
        Color stroke = null;
        switch (style) {
            case PRIMARY:
                fill = !enabled ? Theme.ACCENT_DIM : pressed ? Theme.ACCENT.darker() : hover ? brighter(Theme.ACCENT) : Theme.ACCENT;
                text = enabled ? Theme.BG : Theme.withAlpha(Theme.BG, 160);
                break;
            case DANGER:
                fill = !enabled ? Theme.withAlpha(Theme.ERROR, 60) : pressed ? Theme.ERROR.darker() : hover ? brighter(Theme.ERROR) : Theme.ERROR;
                text = Theme.BG;
                break;
            case TAB:
                fill = active ? Theme.withAlpha(Theme.ACCENT, 30) : hover ? Theme.SURFACE_2 : Theme.withAlpha(Theme.SURFACE_2, 0);
                text = active ? Theme.ACCENT : hover ? Theme.TEXT : Theme.TEXT_MUTED;
                stroke = active ? Theme.withAlpha(Theme.ACCENT, 120) : null;
                break;
            default: // SECONDARY
                fill = pressed ? Theme.BORDER : hover ? Theme.SURFACE_2.brighter() : Theme.SURFACE_2;
                text = enabled ? Theme.TEXT : Theme.TEXT_FAINT;
                stroke = hover && enabled ? Theme.ACCENT_DIM : Theme.BORDER;
        }

        g.setColor(fill);
        g.fillRoundRect(0, 0, w - 1, h - 1, Theme.RADIUS_SMALL, Theme.RADIUS_SMALL);
        if (stroke != null) {
            g.setColor(stroke);
            g.drawRoundRect(0, 0, w - 1, h - 1, Theme.RADIUS_SMALL, Theme.RADIUS_SMALL);
        }

        g.setFont(getFont());
        g.setColor(text);
        FontMetrics fm = g.getFontMetrics();
        int tx = (w - fm.stringWidth(getText())) / 2;
        int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
        g.drawString(getText(), tx, ty);
        g.dispose();
    }

    private static Color brighter(Color c) {
        return new Color(Math.min(255, c.getRed() + 30), Math.min(255, c.getGreen() + 30), Math.min(255, c.getBlue() + 30));
    }
}
