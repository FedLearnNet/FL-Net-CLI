package bio.cosy.flnet.cli.deploy.backup;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.compose.ComposeConfigBO;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ListHelper;
import bio.cosy.flnet.cli.helper.ProcessResult;
import bio.cosy.flnet.cli.system.FileBO;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.List;

@ApplicationScoped
public class BackupDatabaseBO {
    @Inject
    ComposeBO composeBO;

    @Inject
    ComposeConfigBO composeConfigBO;

    @Inject
    FileBO fileBO;

    @Inject
    ProcessBO processBO;

    public List<DatabaseDump> backup(BaseFLNetDeployableInstance instance, Path target) {
        Path dumps = target.resolve(DeploymentBackup.DATABASES);
        fileBO.createOwnerOnlyDirectory(dumps);
        List<DatabaseDump> databases = BackupHelper.databasesOf(composeConfigBO.config(instance));
        for (DatabaseDump database : databases) {
            ConsoleHelper.info("Dumping " + database.getDatabase() + " of " + database.getService());
            // owner only, a dump holds personal data
            fileBO.createOwnerOnlyFile(dumps.resolve(database.getFile()));
            ProcessResult result = processBO.runToFile(instance.getDirectory(), composeBO.command(instance, List.of("exec", "-T",
                            database.getService(), "pg_dump", "-U", database.getUser(), "-d", database.getDatabase())),
                    dumps.resolve(database.getFile()));
            result.requireSuccess("Dumping " + database.getDatabase() + " of " + database.getService());
        }
        return databases;
    }

    public void restoreDatabases(BaseFLNetDeployableInstance instance, List<DatabaseDump> databases, Path dumps) {
        // nothing may write while the databases are replaced
        composeBO.startBox(instance);
        composeBO.run(instance, List.of("stop"));
        composeBO.run(instance, ListHelper.concat(List.of("up", "-d", "--wait"), databases.stream().map(DatabaseDump::getService).toList()));
        for (DatabaseDump database : databases) {
            ConsoleHelper.info("Restoring " + database.getDatabase() + " of " + database.getService());
            String service = database.getService();
            String user = database.getUser();
            composeBO.run(instance, List.of("exec", "-T", service, "dropdb", "-U", user, "--force", "--if-exists", database.getDatabase()));
            composeBO.run(instance, List.of("exec", "-T", service, "createdb", "-U", user, database.getDatabase()));
            ProcessResult result = processBO.runFromFile(instance.getDirectory(), composeBO.command(instance, List.of("exec", "-T",
                    service, "psql", "-q", "-U", user, "-d", database.getDatabase(), "-v", "ON_ERROR_STOP=1")), dumps.resolve(database.getFile()));
            result.requireSuccess("Restoring " + database.getDatabase() + " of " + database.getService());
        }
    }
}
