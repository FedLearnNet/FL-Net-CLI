package bio.cosy.flnet.cli.deploy.upgrade;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.backup.BackupBO;
import bio.cosy.flnet.cli.deploy.backup.BackupHelper;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;

@ApplicationScoped
public class UpgradeBackupBO {
    private static final String BACKUP_PREFIX = "upgrade_";
    private static final int KEEP_BACKUPS = 2;

    @Inject
    BackupBO backupBO;

    @Inject
    BackupStateSaver backupStateSaver;

    @Inject
    FileBO fileBO;

    public <T extends BaseFLNetDeployableInstance> String createAutobackup(T instance, Path directory, UpgradeState state) {
        String name = BACKUP_PREFIX + OffsetDateTime.now(ZoneOffset.UTC).format(BackupHelper.NAME_TIME);
        try {
            backupBO.create(instance, name, true);
        } catch (RuntimeException e) {
            // nothing changed yet, the prepared version can be applied again
            state.start(UpgradeStep.PREPARE, "Backup failed: " + e.getMessage());
            state.setDone(true);
            backupStateSaver.save(directory, state);
            throw e;
        }
        return name;
    }


    public <T extends BaseFLNetDeployableInstance> void prune(T instance) {
        try {
            Path backups = BackupHelper.backupsDir(instance);
            fileBO.list(backups).stream()
                    .filter(path -> path.getFileName().toString().startsWith(BACKUP_PREFIX))
                    .sorted(Comparator.reverseOrder())
                    .skip(KEEP_BACKUPS)
                    .forEach(fileBO::delete);
        } catch (CliException e) {
            ConsoleHelper.warn("Could not remove old backups: " + e.getMessage());
        }
    }
}
