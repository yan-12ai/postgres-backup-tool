package com.dbbackup.gui;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;

/**
 * Slim progress bar with an animated "sliding glow".
 * <p>
 * While running, a 30 ms Swing {@link Timer} (~33 fps) moves a soft highlight
 * across the bar. {@link #setProgress(double)} fills it deterministically;
 * with no progress set it behaves as an indeterminate bar.
 */
public class ProgressBar extends JComponent {

    public enum State { IDLE, RUNNING, SUCCESS, FAILED }

    private static final int FRAME_MS = 30;

    private final Timer timer;
    private State state = State.IDLE;
    private double progress = -1;   // <0 = indeterminate
    private float glowX;            // 0..1 position of the glow centre
    private String label = "Idle";

    public ProgressBar() {
        setOpaque(false);
        setFont(Theme.FONT_SMALL);
        timer = new Timer(FRAME_MS, e -> {
            glowX += 0.012f;
            if (glowX > 1.3f) glowX = -0.3f;
            repaint();
        });
    }

    public void start(String text) {
        state = State.RUNNING;
        progress = -1;
        label = text;
        glowX = -0.3f;
        timer.start();
        repaint();
    }

    /** @param fraction 0..1, or negative for indeterminate */
    public void setProgress(double fraction) {
        this.progress = fraction < 0 ? -1 : Math.min(1, fraction);
        repaint();
    }

    public void setLabel(String text) {
        this.label = text;
        repaint();
    }

    public void finish(boolean success, String text) {
        timer.stop();
        state = success ? State.SUCCESS : State.FAILED;
        progress = 1;
        label = text;
        repaint();
    }

    public void reset() {
        timer.stop();
        state = State.IDLE;
        progress = -1;
        label = "Idle";
        repaint();
    }

    public State getState() {
        return state;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(400, 30);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        Theme.antialias(g);
        int w = getWidth();
        int barY = getHeight() - 8;
        int barH = 6;

        // label row
        g.setFont(getFont());
        g.setColor(state == State.FAILED ? Theme.ERROR : state == State.SUCCESS ? Theme.SUCCESS : Theme.TEXT_MUTED);
        g.drawString(label, 0, g.getFontMetrics().getAscent());
        if (state == State.RUNNING && progress >= 0) {
            String pct = Math.round(progress * 100) + "%";
            int pw = g.getFontMetrics().stringWidth(pct);
            g.setColor(Theme.ACCENT);
            g.drawString(pct, w - pw, g.getFontMetrics().getAscent());
        }

        // track
        Shape track = new RoundRectangle2D.Float(0, barY, w, barH, barH, barH);
        g.setColor(Theme.SURFACE_2);
        g.fill(track);
        g.setClip(track);

        Color fillColor = state == State.FAILED ? Theme.ERROR : state == State.SUCCESS ? Theme.SUCCESS : Theme.ACCENT;
        if (state == State.RUNNING) {
            if (progress >= 0) {
                g.setColor(Theme.withAlpha(fillColor, 200));
                g.fillRect(0, barY, (int) (w * progress), barH);
            } else {
                g.setColor(Theme.withAlpha(fillColor, 40));
                g.fillRect(0, barY, w, barH);
            }
            // sliding glow
            int cx = (int) (glowX * w);
            int half = Math.max(60, w / 6);
            g.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
            g.setPaint(new GradientPaint(cx - half, 0, Theme.withAlpha(Color.WHITE, 0), cx, 0, Theme.withAlpha(Color.WHITE, 150), false));
            g.fillRect(cx - half, barY, half, barH);
            g.setPaint(new GradientPaint(cx, 0, Theme.withAlpha(Color.WHITE, 150), cx + half, 0, Theme.withAlpha(Color.WHITE, 0), false));
            g.fillRect(cx, barY, half, barH);
        } else if (state != State.IDLE) {
            g.setColor(fillColor);
            g.fillRect(0, barY, w, barH);
        }
        g.dispose();
    }
}
