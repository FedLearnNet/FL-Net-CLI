package bio.cosy.flnet.cli.deploy.upgrade;

import bio.cosy.flnet.cli.deploy.backup.BackupBO;
import bio.cosy.flnet.cli.deploy.backup.BackupHelper;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Date;
import java.util.List;

@ApplicationScoped
public class BackupStateSaver {
    public static final String STATE_FILE = "state.json";

    @Inject
    FileBO fileBO;

    @Inject
    ObjectMapper objectMapper;

    public void save(Path directory, UpgradeState state) {
        state.setUpdatedAt(new Date());
        fileBO.writeAtomic(directory.resolve(BackupBO.UPDATES_DIRECTORY).resolve(STATE_FILE), objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(state));
    }

    // keeps what failed for the next run and the admin page
    public void fail(Path directory, UpgradeState state, String message) {
        state.setLastLogMessage(message);
        save(directory, state);
    }

    public void saveAll(Path directory, Path copy) {
        fileBO.copyTree(directory, copy, List.of(BackupHelper.DIRECTORY, BackupBO.UPDATES_DIRECTORY));
    }

    public UpgradeState load(Path updates) {
        Path file = updates.resolve(STATE_FILE);
        if (!fileBO.isFile(file)) {
            return new UpgradeState();
        }
        try {
            return objectMapper.readValue(fileBO.read(file), UpgradeState.class);
        } catch (JacksonException e) {
            throw new CliException("Could not read " + file + ": " + e.getMessage());
        }
    }
}
