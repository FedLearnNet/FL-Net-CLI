package bio.cosy.flnet.cli.migration;

import bio.cosy.flnet.cli.base.deployment.DeploymentKind;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.system.FileBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The shipped steps: src/main/resources/migrations/&lt;version&gt;/steps.json of every file in the manifest, read once.
 */
@ApplicationScoped
public class MigrationCatalog {

    @Inject
    FileBO fileBO;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    Validator validator;

    private List<MigrationStep> steps;

    public List<MigrationStep> steps() {
        if (steps == null) {
            List<MigrationStep> read = new ArrayList<>();
            fileBO.readResource(MigrationHelper.MANIFEST)
                    .lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty())
                    .forEach(file -> read.addAll(read(file.substring(0, file.indexOf('/')), fileBO.readResource(MigrationHelper.ROOT + file))));
            steps = read;
        }
        return steps;
    }

    public List<MigrationStep> select(DeploymentKind kind, ReleaseVersion from, ReleaseVersion to) {
        return MigrationHelper.select(steps(), kind, from, to);
    }

    List<MigrationStep> read(String version, String json) {
        if (ReleaseVersion.parse(version).filter(ReleaseVersion::isRelease).isEmpty()) {
            throw new IllegalStateException("Migration folder " + version + " is no release version such as 1.3.0.");
        }
        try {
            // a misspelt key is an error, not a step that does nothing
            List<MigrationStep> read = objectMapper.readerFor(MigrationHelper.STEPS)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(json);
            for (MigrationStep step : read) {
                step.setVersion(version);
                Set<ConstraintViolation<MigrationStep>> violations = validator.validate(step);
                if (!violations.isEmpty()) {
                    String problems = violations.stream().map(ConstraintViolation::getMessage).sorted().collect(Collectors.joining(", "));
                    throw new IllegalStateException("Migration " + version + ", step '" + step.getDescription() + "': " + problems + ".");
                }
            }
            return read;
        } catch (JacksonException e) {
            throw new IllegalStateException("Migration " + version + " is no valid steps.json: " + e.getMessage(), e);
        }
    }
}
