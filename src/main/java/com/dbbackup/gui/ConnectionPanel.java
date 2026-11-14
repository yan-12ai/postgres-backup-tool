package com.dbbackup.gui;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.util.Logger;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.concurrent.ExecutionException;

/** Connection form shared by the Backup and Restore tabs, with a non-destructive "Test" button. */
public class ConnectionPanel extends RoundedPanel {

    private final JTextField host = Theme.textField(env("PGHOST", "localhost"), 14);
    private final JTextField port = Theme.textField(env("PGPORT", "5432"), 6);
    private final JTextField database = Theme.textField(env("PGDATABASE", ""), 14);
    private final JTextField schema = Theme.textField("public", 10);
    private final JTextField user = Theme.textField(env("PGUSER", "postgres"), 14);
    private final JPasswordField password = Theme.passwordField(14);
    private final RoundedButton testButton = new RoundedButton("Test connection", RoundedButton.Style.SECONDARY);
    private final StatusDot status = new StatusDot();
    private final JLabel statusText = Theme.label("Not tested");

    public ConnectionPanel() {
        super(new BorderLayout(0, 12));
        String pw = System.getenv("PGPASSWORD");
        if (pw != null) password.setText(pw);

        add(Theme.sectionLabel("Database connection"), BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        addRow(form, 0, "Host", host, "Port", port);
        addRow(form, 1, "Database", database, "Schema", schema);
        addRow(form, 2, "User", user, "Password", password);
        add(form, BorderLayout.CENTER);

        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        south.setOpaque(false);
        south.add(testButton);
        south.add(status);
        south.add(statusText);
        add(south, BorderLayout.SOUTH);

        testButton.addActionListener(e -> testConnection());
    }

    private static void addRow(JPanel p, int row, String l1, JComponent c1, String l2, JComponent c2) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = row;
        g.insets = new Insets(4, 0, 4, 10);
        g.anchor = GridBagConstraints.WEST;

        g.gridx = 0; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        p.add(Theme.label(l1), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL;
        p.add(c1, g);
        g.gridx = 2; g.weightx = 0; g.fill = GridBagConstraints.NONE;
        g.insets = new Insets(4, 14, 4, 10);
        p.add(Theme.label(l2), g);
        g.gridx = 3; g.weightx = 0.6; g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(4, 0, 4, 0);
        p.add(c2, g);
    }

    /**
     * Builds a validated config from the form.
     *
     * @throws IllegalArgumentException with a user-readable message if a field is invalid
     */
    public DatabaseConfig buildConfig() {
        int p;
        try {
            p = Integer.parseInt(port.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Port must be a number");
        }
        return DatabaseConfig.builder()
                .host(host.getText().trim())
                .port(p)
                .database(database.getText().trim())
                .schema(schema.getText().trim())
                .username(user.getText().trim())
                .password(new String(password.getPassword()))
                .build();
    }

    public void setFormEnabled(boolean enabled) {
        for (JComponent c : new JComponent[]{host, port, database, schema, user, password, testButton}) {
            c.setEnabled(enabled);
        }
    }

    private void testConnection() {
        DatabaseConfig cfg;
        try {
            cfg = buildConfig();
        } catch (IllegalArgumentException ex) {
            setStatus(Theme.ERROR, ex.getMessage());
            Logger.error("Invalid connection settings: " + ex.getMessage());
            return;
        }
        testButton.setEnabled(false);
        setStatus(Theme.WARN, "Connecting…");

        new SwingWorker<String, Void>() {
            private long millis;

            @Override
            protected String doInBackground() throws Exception {
                long t0 = System.nanoTime();
                String version = new ConnectionManager(cfg).testConnection();
                millis = (System.nanoTime() - t0) / 1_000_000;
                return version;
            }

            @Override
            protected void done() {
                testButton.setEnabled(true);
                try {
                    String version = get();
                    setStatus(Theme.SUCCESS, "Connected · " + shortVersion(version) + " · " + millis + " ms");
                    Logger.success("Connection OK: " + version + " (" + millis + " ms)");
                } catch (ExecutionException ex) {
                    String msg = ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage();
                    setStatus(Theme.ERROR, "Failed");
                    Logger.error(msg);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void setStatus(Color c, String text) {
        status.color = c;
        status.repaint();
        statusText.setText(text);
        statusText.setForeground(c == Theme.ERROR ? Theme.ERROR : Theme.TEXT_MUTED);
    }

    private static String shortVersion(String v) {
        int paren = v.indexOf(" (");
        return paren > 0 ? v.substring(0, paren) : v;
    }

    private static String env(String k, String def) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? def : v;
    }

    /** Small coloured status indicator. */
    private static final class StatusDot extends JComponent {
        Color color = Theme.TEXT_FAINT;

        StatusDot() {
            setPreferredSize(new java.awt.Dimension(12, 12));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.antialias(g);
            int y = (getHeight() - 10) / 2;
            g.setColor(Theme.withAlpha(color, 60));
            g.fillOval(0, y - 1, 12, 12);
            g.setColor(color);
            g.fillOval(2, y + 1, 8, 8);
            g.dispose();
        }
    }
}
