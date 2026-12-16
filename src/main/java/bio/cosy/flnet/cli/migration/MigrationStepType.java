package bio.cosy.flnet.cli.migration;

// env changes a file before the start, exec runs a command in a started service, keycloak brings the realm to the realm file
public enum MigrationStepType {
    ENV,
    EXEC,
    KEYCLOAK
}
