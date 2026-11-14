package com.dbbackup.gui;

import com.dbbackup.config.DatabaseConfig;
import com.dbbackup.exception.RestoreException;
import com.dbbackup.model.RestoreResult;
import com.dbbackup.restore.RestoreManager;
import com.dbbackup.util.Logger;

import javax.swing.BorderFactory;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.GridBagLayout;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutionException;

/** "Restore" tab: pick a .sql backup, validate it offline, restore it transactionally. */
public class RestorePanel extends RoundedPanel {

    private final AppWindow app;
    private final JTextField file = Theme.textField("", 28);
    private final RoundedButton browse = new RoundedButton("Browse…", RoundedButton.Style.SECONDARY);
    private final RoundedButton validate = new RoundedButton("Validate", RoundedButton.Style.SECONDARY);
    private final RoundedButton restore = new RoundedButton("Restore", RoundedButton.Style.DANGER);
    private final JLabel summary = Theme.label(" ");

    public RestorePanel(AppWindow app) {
        super(new BorderLayout(0, 14));
        this.app = app;

        add(Theme.sectionLabel("Restore from backup"), BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        BackupPanel.row(form, 0, "Backup file", BackupPanel.withButton(file, browse));
        JLabel note = BackupPanel.hint("<html>All statements run in one transaction. If any statement fails, "
                + "everything is rolled back and the database is left unchanged.<br>"
                + "Tables contained in the backup are dropped and recreated. "
                + "For CSV backups, restore the bundle's schema.sql here, then load the CSV files (see manifest.txt).</html>");
        BackupPanel.row(form, 1, "", note);
        JPanel formHolder = new JPanel(new BorderLayout());
        formHolder.setOpaque(false);
        formHolder.add(form, BorderLayout.NORTH);
        add(formHolder, BorderLayout.CENTER);

        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        actions.add(BackupPanel.flow(validate, restore), BorderLayout.WEST);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        actions.add(summary, BorderLayout.CENTER);
        add(actions, BorderLayout.SOUTH);

        browse.addActionListener(e -> chooseFile());
        validate.addActionListener(e -> validateFile());
        restore.addActionListener(e -> startRestore());
    }

    private Path selectedFile() {
        String s = file.getText().trim();
        if (s.isEmpty()) {
            app.showError("No file selected", "Choose a .sql backup file first.");
            return null;
        }
        return Paths.get(s);
    }

    private void chooseFile() {
        JFileChooser fc = new JFileChooser(file.getText().isBlank() ? Paths.get("backups").toAbsolutePath().toString() : file.getText());
        fc.setFileFilter(new FileNameExtensionFilter("SQL backups (*.sql)", "sql"));
        fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (fc.showOpenDialog(app) == JFileChooser.APPROVE_OPTION) {
            Path p = fc.getSelectedFile().toPath();
            // selecting a CSV bundle directory → point at its schema.sql
            if (p.toFile().isDirectory() && p.resolve("schema.sql").toFile().isFile()) {
                p = p.resolve("schema.sql");
                Logger.info("CSV bundle selected - using its schema.sql");
            }
            file.setText(p.toAbsolutePath().toString());
            summary.setText(" ");
        }
    }

    private void validateFile() {
        Path p = selectedFile();
        if (p == null) return;
        try {
            // validation is offline; any well-formed config will do
            DatabaseConfig placeholder = DatabaseConfig.builder().database("validate").username("validate").build();
            int n = new RestoreManager(placeholder).validateBackupFile(p);
            summary.setForeground(Theme.SUCCESS);
            summary.setText("Valid · " + n + " statements");
        } catch (RestoreException ex) {
            summary.setForeground(Theme.ERROR);
            summary.setText("Invalid");
            Logger.error(ex.getMessage());
        }
    }

    private void startRestore() {
        Path p = selectedFile();
        if (p == null) return;
        DatabaseConfig db = app.requireConnection();
        if (db == null) return;

        int ok = JOptionPane.showConfirmDialog(app,
                "<html>Restore <b>" + p.getFileName() + "</b> into database <b>" + db.getDatabase()
                        + "</b> on " + db.getHost() + ":" + db.getPort() + "?<br><br>"
                        + "Tables contained in the backup will be dropped and recreated.</html>",
                "Confirm restore", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) {
            return;
        }

        setRunning(true);
        summary.setText(" ");
        app.progress().start("Restoring " + p.getFileName() + "…");

        new SwingWorker<RestoreResult, int[]>() {
            @Override
            protected RestoreResult doInBackground() throws Exception {
                return new RestoreManager(db)
                        .setProgressListener((cur, total, item) -> publish(new int[]{cur, total}))
                        .restore(p);
            }

            @Override
            protected void process(List<int[]> chunks) {
                int[] last = chunks.get(chunks.size() - 1);
                app.progress().setProgress(last[0] / (double) last[1]);
                app.progress().setLabel("Executing statement " + last[0] + " of " + last[1]);
            }

            @Override
            protected void done() {
                setRunning(false);
                try {
                    RestoreResult r = get();
                    app.progress().finish(true, "Restore complete · " + r.getFormattedDuration());
                    summary.setForeground(Theme.SUCCESS);
                    summary.setText(r.getStatementsExecuted() + " statements executed");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    app.progress().finish(false, "Restore failed · rolled back");
                    summary.setForeground(Theme.ERROR);
                    summary.setText("Failed — database unchanged");
                    if (!(ex.getCause() instanceof RestoreException)) {
                        Logger.error("Unexpected error: " + ex.getCause());
                    }
                }
            }
        }.execute();
    }

    private void setRunning(boolean busy) {
        file.setEnabled(!busy);
        browse.setEnabled(!busy);
        validate.setEnabled(!busy);
        restore.setEnabled(!busy);
        app.setBusy(busy);
    }
}
