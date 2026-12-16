package bio.cosy.flnet.cli.migration.keycloak;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.JsonHelper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Set;

/**
 * Brings the realm of a running Keycloak to the bundled realm file, which Keycloak imports only once ('--import-realm'
 * skips an existing realm). Changed realm settings are updated, missing clients, roles, groups and users added; users,
 * passwords and client secrets that exist stay as they are.
 */
@ApplicationScoped
public class KeycloakMigrationBO {

    @Inject
    KeycloakComposeActions composeActions;

    public KeycloakMigration plan(BaseFLNetDeployableInstance instance) {
        JsonNode bundled = composeActions.loadBundledRealm(instance);
        String realm = bundled.path("realm").asString();
        JsonNode current = composeActions.readCurrentSettings(instance, realm);
        KeycloakMigration migration = new KeycloakMigration();
        migration.setRealm(realm);
        migration.setSettings(KeycloakHelper.settingChanges(bundled, current, migration.getChanges()));
        missing(instance, realm, bundled.path("clients"), "clients", "clientId", "client", migration.getMissing());
        missing(instance, realm, bundled.path("roles").path("realm"), "roles", "name", "role", migration.getMissing());
        missing(instance, realm, bundled.path("groups"), "groups", "name", "group", migration.getMissing());
        migration.setPartialImport(JsonHelper.pick(bundled, KeycloakHelper.IMPORTED));
        return migration;
    }

    public void showRealm(BaseFLNetDeployableInstance instance) {
        KeycloakMigration migration = plan(instance);
        if (migration.isUpToDate()) {
            ConsoleHelper.info("    realm " + migration.getRealm() + " is up to date");
        }
        migration.getChanges().forEach(change -> ConsoleHelper.info("    change " + change));
        migration.getMissing().forEach(missing -> ConsoleHelper.info("    add " + missing));
    }

    public void apply(BaseFLNetDeployableInstance instance, KeycloakMigration migration) {
        String realm = migration.getRealm();
        if (!migration.getChanges().isEmpty()) {
            composeActions.updateSettings(instance, realm, migration.getSettings());
            ConsoleHelper.success("Updated " + migration.getChanges().size() + " setting(s) of realm " + realm + ".");
        }
        if (!migration.getMissing().isEmpty()) {
            List<String> added = KeycloakHelper.added(composeActions.partialImport(instance, realm, migration.getPartialImport()));
            if (added.isEmpty()) {
                ConsoleHelper.success("Added to realm " + realm + ": nothing.");
            } else {
                ConsoleHelper.success("Added to realm " + realm + ": " + String.join(", ", added) + ".");
            }
        }
    }

    // plan and apply without asking, e.g. in an upgrade
    public void migrate(BaseFLNetDeployableInstance instance) {
        KeycloakMigration migration = plan(instance);
        if (migration.isUpToDate()) {
            ConsoleHelper.success("Realm " + migration.getRealm() + " is up to date.");
            return;
        }
        apply(instance, migration);
    }

    // entries of the realm file that the server lacks, by the field that names them
    private void missing(BaseFLNetDeployableInstance instance, String realm, JsonNode bundled, String resource, String field, String type,
            List<String> missing) {
        Set<String> existing = composeActions.readNames(instance, realm, resource, field);
        JsonHelper.fieldValues(bundled, field).stream().filter(name -> !existing.contains(name)).sorted()
                .forEach(name -> missing.add(type + " " + name));
    }
}
