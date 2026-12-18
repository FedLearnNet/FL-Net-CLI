package bio.cosy.flnet.cli.deploy.backup;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.JsonHelper;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import tools.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public class BackupHelper {

    public static final String DIRECTORY = "backups";
    public static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,99}");

    public static DeploymentBackup create(BaseFLNetDeployableInstance instance, String name, boolean all) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String backupName = name == null ? "backup_" + now.format(NAME_TIME) : requireValidName(name);
        DeploymentBackup backup = new DeploymentBackup();
        backup.setName(backupName);
        backup.setCreatedAt(Date.from(now.toInstant()));
        backup.setVersion(instance.getImageTag());
        backup.setBackUpAll(all);
        return backup;
    }

    public static String requireValidName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw CliException.usage("Invalid backup name '" + name + "'. Use letters, digits, '.', '_' and '-'.");
        }
        return name;
    }


    public static Path backupsDir(BaseFLNetDeployableInstance instance) {
        return instance.resolve(DIRECTORY);
    }

    public static Path backupsDir(BaseFLNetDeployableInstance instance, DeploymentBackup backup) {
        return backupsDir(instance).resolve(backup.getName());
    }

    // the services migrate older databases forward, never newer ones back
    public static void requireNotNewer(DeploymentBackup backup, BaseFLNetDeployableInstance instance) {
        Optional<ReleaseVersion> of = ReleaseVersion.parse(backup.getVersion());
        Optional<ReleaseVersion> installed = ReleaseVersion.parse(instance.getImageTag());
        if (of.isPresent() && installed.isPresent() && of.get().compareTo(installed.get()) > 0) {
            throw CliException.usage("Backup '" + backup.getName() + "' holds only the databases of " + backup.getVersion()
                    + ", newer than the installed " + instance.getImageTag() + ". Upgrade to " + backup.getVersion() + " first.");
        }
    }

    // the postgres services of the resolved compose file, by POSTGRES_DB and POSTGRES_USER
    public static List<DatabaseDump> databasesOf(JsonNode config) {
        List<DatabaseDump> databases = new ArrayList<>();
        for (Map.Entry<String, JsonNode> service : config.path("services").properties()) {
            JsonNode environment = service.getValue().path("environment");
            String database = JsonHelper.findEnv(environment, "POSTGRES_DB");
            String user = JsonHelper.findEnv(environment, "POSTGRES_USER");
            if (database != null && user != null) {
                databases.add(new DatabaseDump(service.getKey(), user, database, service.getKey() + ".sql"));
            }
        }
        return databases;
    }
}
