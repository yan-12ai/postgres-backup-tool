package com.dbbackup.gui;

import com.dbbackup.backup.BackupManager;
import com.dbbackup.backup.SchemaExtractor;
import com.dbbackup.config.BackupConfig;
import com.dbbackup.config.BackupFormat;
import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.connection.ConnectionManager;
import com.dbbackup.model.BackupResult;
import com.dbbackup.util.Logger;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

/** "Backup" tab: format, contents, destination and table selection. */
public class BackupPanel extends RoundedPanel {

    private final AppWindow app;

    private final JRadioButton sqlFormat = Theme.radio("SQL script (.sql)", true);
    private final JRadioButton csvFormat = Theme.radio("CSV bundle (folder)", false);
    private final JCheckBox includeSchema = Theme.checkBox("Schema", true);
    private final JCheckBox includeData = Theme.checkBox("Data", true);
    private final JTextField outputDir = Theme.textField(Paths.get("backups").toAbsolutePath().toString(), 28);
    private final JTextField tables = Theme.textField("", 28);
    private final JTextField batchSize = Theme.textField(String.valueOf(BackupConfig.DEFAULT_BATCH_SIZE), 6);
    private final RoundedButton browse = new RoundedButton("Browse…", RoundedButton.Style.SECONDARY);
    private final RoundedButton pickTables = new RoundedButton("Choose…", RoundedButton.Style.SECONDARY);
    private final RoundedButton start = new RoundedButton("Start backup", RoundedButton.Style.PRIMARY);
    private final RoundedButton cancel = new RoundedButton("Cancel", RoundedButton.Style.SECONDARY);
    private final RoundedButton openFolder = new RoundedButton("Open folder", RoundedButton.Style.SECONDARY);
    private final JLabel summary = Theme.label(" ");

    private BackupManager running;
    private Path lastOutput;

    public BackupPanel(AppWindow app) {
        super(new BorderLayout(0, 14));
        this.app = app;

        ButtonGroup g = new ButtonGroup();
        g.add(sqlFormat);
        g.add(csvFormat);
        tables.setToolTipText("Leave empty to back up every table, or enter a comma-separated list");

        add(Theme.sectionLabel("Backup options"), BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        int r = 0;
        row(form, r++, "Format", flow(sqlFormat, csvFormat));
        row(form, r++, "Include", flow(includeSchema, includeData));
        row(form, r++, "Output folder", withButton(outputDir, browse));
        row(form, r++, "Tables", withButton(tables, pickTables));
        row(form, r++, "Batch size", flow(batchSize, hint("rows per fetch / INSERT")));
        JPanel formHolder = new JPanel(new BorderLayout());
        formHolder.setOpaque(false);
        formHolder.add(form, BorderLayout.NORTH);
        add(formHolder, BorderLayout.CENTER);

        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        actions.add(flow(start, cancel, openFolder), BorderLayout.WEST);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        actions.add(summary, BorderLayout.CENTER);
        add(actions, BorderLayout.SOUTH);

        cancel.setEnabled(false);
        openFolder.setVisible(false);

        browse.addActionListener(e -> chooseDirectory());
        pickTables.addActionListener(e -> chooseTables());
        start.addActionListener(e -> startBackup());
        cancel.addActionListener(e -> {
            if (running != null) {
                running.cancel();
                Logger.warn("Cancelling after the current table...");
            }
        });
        openFolder.addActionListener(e -> openOutput());
    }

    // ---------------------------------------------------------------- actions

    private void startBackup() {
        DatabaseConfig db = app.requireConnection();
        if (db == null) {
            return;
        }
        BackupConfig cfg;
        try {
            cfg = BackupConfig.builder()
                    .format(csvFormat.isSelected() ? BackupFormat.CSV : BackupFormat.SQL)
                    .outputDirectory(outputDir.getText().trim())
                    .includeSchema(includeSchema.isSelected())
                    .includeData(includeData.isSelected())
                    .batchSize(parseBatch())
                    .tables(Arrays.asList(tables.getText().split(",")))
                    .build();
        } catch (IllegalArgumentException ex) {
            app.showError("Invalid backup options", ex.getMessage());
            return;
        }

        BackupManager manager = new BackupManager(db, cfg);
        running = manager;
        setRunning(true);
        summary.setText(" ");
        openFolder.setVisible(false);
        app.progress().start("Connecting to " + db.getHost() + "…");

        new SwingWorker<BackupResult, Object[]>() {
            @Override
            protected BackupResult doInBackground() {
                manager.setProgressListener((cur, total, item) -> publish(new Object[]{cur, total, item}));
                return manager.performBackup();
            }

            @Override
            protected void process(List<Object[]> chunks) {
                Object[] last = chunks.get(chunks.size() - 1);
                int cur = (Integer) last[0];
                int total = (Integer) last[1];
                app.progress().setProgress((cur - 1) / (double) total);
                app.progress().setLabel("Backing up " + last[2] + "  (" + cur + "/" + total + ")");
            }

            @Override
            protected void done() {
                running = null;
                setRunning(false);
                try {
                    BackupResult r = get();
                    if (r.isSuccess()) {
                        lastOutput = r.getOutputPath();
                        app.progress().finish(true, "Backup complete · " + r.getFormattedDuration());
                        summary.setForeground(Theme.SUCCESS);
                        summary.setText(String.format("%d tables · %,d rows · %s → %s", r.getTableCount(),
                                r.getTotalRows(), BackupResult.formatBytes(r.getSizeBytes()),
                                r.getOutputPath().getFileName()));
                        openFolder.setVisible(Desktop.isDesktopSupported());
                    } else {
                        app.progress().finish(false, "Backup failed");
                        summary.setForeground(Theme.ERROR);
                        summary.setText(r.getErrorMessage());
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    app.progress().finish(false, "Backup failed");
                    Logger.error("Unexpected error: " + ex.getCause());
                }
            }
        }.execute();
    }

    /** Fetches the table list in the background and lets the user multi-select. */
    private void chooseTables() {
        DatabaseConfig db = app.requireConnection();
        if (db == null) {
            return;
        }
        pickTables.setEnabled(false);
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                try (ConnectionManager cm = new ConnectionManager(db)) {
                    return new SchemaExtractor(cm.getConnection(), db.getSchema()).listTableNames();
                }
            }

            @Override
            protected void done() {
                pickTables.setEnabled(true);
                try {
                    List<String> all = get();
                    if (all.isEmpty()) {
                        app.showError("No tables", "Schema '" + db.getSchema() + "' has no tables.");
                        return;
                    }
                    JList<String> list = new JList<>(all.toArray(new String[0]));
                    list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
                    List<String> current = Arrays.stream(tables.getText().split(","))
                            .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
                    int[] idx = current.stream().mapToInt(all::indexOf).filter(i -> i >= 0).toArray();
                    list.setSelectedIndices(idx);
                    list.setVisibleRowCount(Math.min(14, all.size()));
                    JScrollPane sp = new JScrollPane(list);
                    JPanel p = new JPanel(new BorderLayout(0, 8));
                    p.add(new JLabel("Select tables (Ctrl/Shift-click). Select none for all tables."), BorderLayout.NORTH);
                    p.add(sp, BorderLayout.CENTER);
                    int ok = JOptionPane.showConfirmDialog(app, p, "Choose tables",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                    if (ok == JOptionPane.OK_OPTION) {
                        tables.setText(String.join(", ", list.getSelectedValuesList()));
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Logger.error("Could not list tables: " + ex.getCause().getMessage());
                }
            }
        }.execute();
    }

    private void chooseDirectory() {
        JFileChooser fc = new JFileChooser(outputDir.getText());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Backup destination");
        if (fc.showOpenDialog(app) == JFileChooser.APPROVE_OPTION) {
            outputDir.setText(fc.getSelectedFile().getAbsolutePath());
        }
    }

    private void openOutput() {
        if (lastOutput == null) return;
        try {
            File target = Files.isDirectory(lastOutput) ? lastOutput.toFile() : lastOutput.getParent().toFile();
            Desktop.getDesktop().open(target);
        } catch (Exception ex) {
            Logger.warn("Cannot open folder: " + ex.getMessage());
        }
    }

    private int parseBatch() {
        try {
            return Integer.parseInt(batchSize.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Batch size must be a whole number");
        }
    }

    private void setRunning(boolean busy) {
        start.setEnabled(!busy);
        cancel.setEnabled(busy);
        for (JComponent c : new JComponent[]{sqlFormat, csvFormat, includeSchema, includeData, outputDir,
                tables, batchSize, browse, pickTables}) {
            c.setEnabled(!busy);
        }
        app.setBusy(busy);
    }

    // ---------------------------------------------------------------- layout helpers

    static void row(JPanel p, int r, String label, JComponent field) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = r;
        g.insets = new Insets(5, 0, 5, 14);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0;
        JLabel l = Theme.label(label);
        l.setPreferredSize(new java.awt.Dimension(110, l.getPreferredSize().height));
        p.add(l, g);
        g.gridx = 1;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(5, 0, 5, 0);
        p.add(field, g);
    }

    static JPanel flow(JComponent... cs) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        p.setOpaque(false);
        for (JComponent c : cs) p.add(c);
        ((FlowLayout) p.getLayout()).setHgap(10);
        p.setBorder(BorderFactory.createEmptyBorder(0, -10, 0, 0));
        return p;
    }

    static JPanel withButton(JTextField field, RoundedButton button) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        p.add(field, BorderLayout.CENTER);
        p.add(button, BorderLayout.EAST);
        return p;
    }

    static JLabel hint(String s) {
        JLabel l = new JLabel(s);
        l.setFont(Theme.FONT_SMALL);
        l.setForeground(Theme.TEXT_FAINT);
        return l;
    }
}
