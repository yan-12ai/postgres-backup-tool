package com.dbbackup.gui;

import com.dbbackup.util.Logger;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Colour-coded, timestamped activity log.
 * <p>
 * Implements {@link Logger.LogListener} so it receives the same messages the
 * CLI prints. Logging can come from any thread; every document update is
 * marshalled onto the EDT with {@link SwingUtilities#invokeLater}.
 */
public class LogPanel extends RoundedPanel implements Logger.LogListener {

    private static final int MAX_CHARS = 200_000;

    private final JTextPane text = new JTextPane();
    private final StyledDocument doc = text.getStyledDocument();

    public LogPanel() {
        super(new BorderLayout(0, 8));

        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.X_AXIS));
        header.add(Theme.sectionLabel("Activity log"));
        header.add(Box.createHorizontalGlue());
        RoundedButton clear = new RoundedButton("Clear", RoundedButton.Style.TAB);
        clear.addActionListener(e -> clear());
        header.add(clear);
        add(header, BorderLayout.NORTH);

        text.setEditable(false);
        text.setBackground(Theme.BG);
        text.setForeground(Theme.TEXT);
        text.setFont(Theme.FONT_MONO);
        text.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        text.setCaretColor(Theme.BG);

        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        scroll.getViewport().setBackground(Theme.BG);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        Theme.styleScrollBars(scroll);
        add(scroll, BorderLayout.CENTER);
    }

    @Override
    public void onLog(Logger.Level level, String timestamp, String message) {
        append(level, timestamp, message);
    }

    public void info(String msg)    { append(Logger.Level.INFO, now(), msg); }
    public void success(String msg) { append(Logger.Level.SUCCESS, now(), msg); }
    public void error(String msg)   { append(Logger.Level.ERROR, now(), msg); }

    public void append(Logger.Level level, String timestamp, String message) {
        SwingUtilities.invokeLater(() -> {
            try {
                insert(timestamp + "  ", Theme.TEXT_FAINT, false);
                insert(String.format("%-7s ", level.name()), colorFor(level), true);
                insert(message + "\n", level == Logger.Level.DEBUG ? Theme.TEXT_MUTED : Theme.TEXT, false);
                if (doc.getLength() > MAX_CHARS) {
                    doc.remove(0, doc.getLength() - MAX_CHARS);
                }
                text.setCaretPosition(doc.getLength());
            } catch (BadLocationException ignored) {
                // cannot happen: we always append at the end
            }
        });
    }

    public void clear() {
        SwingUtilities.invokeLater(() -> text.setText(""));
    }

    private void insert(String s, Color c, boolean bold) throws BadLocationException {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, c);
        StyleConstants.setBold(a, bold);
        doc.insertString(doc.getLength(), s, a);
    }

    private static Color colorFor(Logger.Level level) {
        switch (level) {
            case SUCCESS: return Theme.SUCCESS;
            case WARN:    return Theme.WARN;
            case ERROR:   return Theme.ERROR;
            case DEBUG:   return Theme.TEXT_FAINT;
            default:      return Theme.ACCENT;
        }
    }

    private static String now() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
    }
}
