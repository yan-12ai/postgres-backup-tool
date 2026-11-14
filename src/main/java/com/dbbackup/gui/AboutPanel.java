package com.dbbackup.gui;

import javax.swing.BorderFactory;
import javax.swing.JEditorPane;
import java.awt.BorderLayout;

/** "About" tab: what the tool does and how it is built. */
public class AboutPanel extends RoundedPanel {

    public AboutPanel() {
        super(new BorderLayout());
        String accent = hex(Theme.ACCENT);
        String muted = hex(Theme.TEXT_MUTED);
        String text = hex(Theme.TEXT);

        JEditorPane html = new JEditorPane("text/html", ""
                + "<html><body style='font-family:" + Theme.FONT_UI.getFamily() + ";font-size:11pt;color:" + text + "'>"
                + "<div style='color:" + accent + ";font-size:9pt;font-weight:bold'>ABOUT</div>"
                + "<h2 style='margin:4px 0 2px 0'>PostgreSQL Backup Tool <span style='color:" + muted + ";font-size:10pt'>v1.0.0</span></h2>"
                + "<p style='color:" + muted + "'>Java 17 · JDBC · Swing. Schema discovery, SQL / CSV export and "
                + "transactional restore with automatic rollback.</p>"
                + "<div style='color:" + accent + ";font-size:9pt;font-weight:bold;margin-top:10px'>DESIGN PATTERNS</div>"
                + "<table cellpadding='3'>"
                + row("Builder", "DatabaseConfig and BackupConfig validate mandatory fields in build()", muted)
                + row("Strategy", "BackupWriter → SqlBackupWriter / CsvBackupWriter, chosen at runtime", muted)
                + row("Façade", "BackupManager.performBackup() hides connection, extraction and writing", muted)
                + row("Factory Method", "BackupManager.createWriter() picks the writer and names the output", muted)
                + "</table>"
                + "<div style='color:" + accent + ";font-size:9pt;font-weight:bold;margin-top:10px'>NOTES</div>"
                + "<ul style='color:" + muted + ";margin-left:16px'>"
                + "<li>Backups run in a read-only REPEATABLE READ snapshot, so every table is captured at the same instant.</li>"
                + "<li>Rows are streamed in batches (JDBC fetch size) to keep memory flat on large tables.</li>"
                + "<li>The restore parser does not support dollar-quoted function bodies ($$ … $$).</li>"
                + "<li>CSV bundles omit foreign keys and sequence positions.</li>"
                + "</ul>"
                + "<p style='color:" + muted + ";font-size:9pt'>Department of Computer Engineering and Technology, "
                + "MIT World Peace University, Pune.</p>"
                + "</body></html>");
        html.setEditable(false);
        html.setOpaque(false);
        html.setBorder(BorderFactory.createEmptyBorder());
        html.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        add(html, BorderLayout.CENTER);
    }

    private static String row(String name, String desc, String muted) {
        return "<tr><td valign='top' style='font-weight:bold;width:120px'>" + name + "</td>"
                + "<td style='color:" + muted + "'>" + desc + "</td></tr>";
    }

    private static String hex(java.awt.Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }
}
