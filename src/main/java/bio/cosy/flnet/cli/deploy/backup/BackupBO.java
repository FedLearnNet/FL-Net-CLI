package bio.cosy.flnet.cli.deploy.backup;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;

@ApplicationScoped
public class BackupBO {
    public static final String UPDATES_DIRECTORY = "updates";

    @Inject
    FileBO fileBO;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    BackupDatabaseBO databaseBO;

    public DeploymentBackup create(BaseFLNetDeployableInstance instance, String name, boolean all) {
        instance.requireInitialized();
        removeIncomplete(instance);
        DeploymentBackup backup = BackupHelper.create(instance, name, all);
        Path target = BackupHelper.backupsDir(instance, backup);
        if (fileBO.exists(target)) {
            throw CliException.usage("Backup '" + backup.getName() + "' already exists in " + BackupHelper.backupsDir(instance) + ".");
        }
        try {
            fileBO.createOwnerOnlyDirectory(target);
            save(target, backup);
            if (all) {
                saveAll(instance, target);
            }
            List<DatabaseDump> databases = databaseBO.backup(instance, target);
            backup.setDatabases(databases);
            backup.setComplete(true);
            save(target, backup);
        } catch (RuntimeException e) {
            fail(target, backup, e);
            throw e;
        }
        return backup;
    }


    public DeploymentBackup restore(BaseFLNetDeployableInstance instance, String name) {
        instance.requireInitialized();
        Path source = BackupHelper.backupsDir(instance).resolve(BackupHelper.requireValidName(name));
        DeploymentBackup backup = load(source);
        if (!backup.isComplete()) {
            throw new CliException("Backup '" + name + "' is incomplete and cannot be restored.");
        }
        if (backup.isBackUpAll()) {
            fileBO.copyTree(source.resolve(DeploymentBackup.FILES), instance.getDirectory(), List.of());
        } else {
            BackupHelper.requireNotNewer(backup, instance);
        }
        if (!backup.getDatabases().isEmpty()) {
            databaseBO.restoreDatabases(instance, backup.getDatabases(), source.resolve(DeploymentBackup.DATABASES));
        }
        return backup;
    }

    public DeploymentBackup load(Path backup) {
        Path manifest = backup.resolve(DeploymentBackup.MANIFEST);
        if (!fileBO.isFile(manifest)) {
            throw CliException.usage("No backup in " + backup + ".");
        }
        try {
            return objectMapper.readValue(fileBO.read(manifest), DeploymentBackup.class);
        } catch (JacksonException e) {
            throw new CliException("Could not read " + manifest + ": " + e.getMessage());
        }
    }

    void removeIncomplete(BaseFLNetDeployableInstance instance) {
        for (Path entry : fileBO.list(BackupHelper.backupsDir(instance))) {
            // folders without manifest are not ours, e.g. those of create-backup.sh
            if (fileBO.isFile(entry.resolve(DeploymentBackup.MANIFEST)) && !load(entry).isComplete()) {
                ConsoleHelper.warn("Removing the incomplete backup " + entry.getFileName());
                fileBO.delete(entry);
            }
        }
    }


    // only the manifest with the reason stays, for the admin page
    private void fail(Path target, DeploymentBackup backup, RuntimeException cause) {
        fileBO.delete(target.resolve(DeploymentBackup.FILES));
        fileBO.delete(target.resolve(DeploymentBackup.DATABASES));
        backup.setMessage(cause.getMessage());
        try {
            save(target, backup);
        } catch (RuntimeException e) {
            fileBO.delete(target);
        }
    }

    private void saveAll(BaseFLNetDeployableInstance instance, Path target) {
        fileBO.copyTree(instance.getDirectory(),
                target.resolve(DeploymentBackup.FILES),
                List.of(BackupHelper.DIRECTORY, UPDATES_DIRECTORY));
    }

    private void save(Path backup, DeploymentBackup content) {
        fileBO.writeAtomic(backup.resolve(DeploymentBackup.MANIFEST), objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(content));
    }
}
