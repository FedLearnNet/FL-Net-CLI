package bio.cosy.flnet.cli.base.deployment;

import java.util.Arrays;
import java.util.Locale;

// where the docker compose project of a deployment runs
public enum DeploymentRuntime {
    // the Docker daemon of this machine
    DOCKER,
    // its own Docker daemon in a privileged container on this machine
    DIND,
    // its own Docker daemon in a privileged pod of the current kubectl context
    KUBERNETES;

    public String cliName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static DeploymentRuntime parse(String value) {
        return Arrays.stream(values()).filter(runtime -> runtime.cliName().equalsIgnoreCase(value == null ? "" : value.strip()))
                .findFirst().orElse(DOCKER);
    }
}
