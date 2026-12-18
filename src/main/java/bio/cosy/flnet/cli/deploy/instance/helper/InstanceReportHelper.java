package bio.cosy.flnet.cli.deploy.instance.helper;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.base.deployment.FLNetPlatformDeployment;
import bio.cosy.flnet.cli.base.env.EnvVariable;
import bio.cosy.flnet.cli.deploy.compose.ComposeBO;
import bio.cosy.flnet.cli.deploy.instance.bo.BaseFLNetDeploymentBO;
import bio.cosy.flnet.cli.helper.ConsoleHelper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class InstanceReportHelper {

    public static void table(ComposeBO composeBO, List<? extends BaseFLNetDeployableInstance> instances) {
        String format = "%-10s %-14s %-42s %-14s %-11s %s";
        ConsoleHelper.infof(format, "KIND", "NAME", "ADDRESS", "PORTS", "RUNTIME", "STATUS");
        for (BaseFLNetDeployableInstance instance : instances) {
            ConsoleHelper.infof(format, instance.getKind().bundle(), instance.getName(), instance.getAddress(),
                    instance.getPorts().stream().map(String::valueOf).collect(Collectors.joining(",")),
                    instance.getRuntime().cliName(), composeBO.containerState(instance));
        }
    }

    public static void details(ComposeBO composeBO, BaseFLNetDeployableInstance instance, String nameFlag) {
        ConsoleHelper.heading(instance.getKind().displayName() + " '" + instance.getName() + "'");
        row("Status", composeBO.containerState(instance));
        row("Runs on", composeBO.describe(instance));
        row("Migrated to", instance.getFlnetVersion() == null ? "unknown (see 'migrate --from')" : instance.getFlnetVersion());
        row("Directory", instance.getDirectory().toString());
        row("Compose project", instance.getProjectName());
        if (instance instanceof FLNetClientDeployment client) {
            row("Address", client.getAddress());
            row("Listens on", client.getBindIp() + ":" + client.getPort());
            row("Network", (client.getPlatformAddress() == null ? "?" : client.getPlatformAddress().toString())
                    + " (relay port " + client.getPlatformRelayPort() + ")");
            row("Federation", client.isFederation() ? "enabled" : "disabled");
        } else if (instance instanceof FLNetPlatformDeployment platform) {
            row("Domain", platform.getAddress());
            row("nginx", platform.getBindIp() + ":" + platform.getNginxPort());
            row("Relay", "0.0.0.0:" + platform.getRelayPort());
            row("Flower SuperLink", "0.0.0.0:" + platform.getFlowerPort() + " (while a Flower training runs)");
            row("Min. clients", String.valueOf(platform.getMinClients()));
            row("Platform aggregator", platform.isPlatformAggregatorEnabled() ? "enabled" : "disabled");
            row("SapBERT embedding", platform.isSapbertEnabled() ? String.valueOf(platform.getSapbertDir()) : "disabled");
        }
        row("SSL in nginx", instance.isSslEnabled() ? String.valueOf(instance.getSslCertificate()) : "no");
        row("Keycloak admin", instance.getSecretsDirectory().resolve("keycloak-secrets.env").toString());
        ConsoleHelper.blank();
        ConsoleHelper.info("Manage it with:");
        ConsoleHelper.command(instance.getKind().command("up|down|pull|stop|restart|status|logs|backup|restore|migrate|compose|clean") + nameFlag);
        ConsoleHelper.command(instance.getKind().command("init") + (nameFlag.isEmpty() ? " --name " + instance.getName() : nameFlag)
                + "    (reconfigure)");
    }

    public static void env(BaseFLNetDeployableInstance instance, Map<String, String> values) {
        ConsoleHelper.heading(".env of " + instance.getKind().displayName() + " '" + instance.getName() + "' (" + instance.getEnvFile() + ")");
        for (EnvVariable variable : instance.getEnvVariables()) {
            ConsoleHelper.info("  " + variable.key() + "=" + variable.in(values, ""));
            ConsoleHelper.info("      " + variable.description());
        }
    }

    private static void row(String label, String value) {
        ConsoleHelper.infof("  %-16s %s", label, value);
    }

    public static void printExport(ComposeBO composeBO, BaseFLNetDeployableInstance instance, String output, boolean keepVariables) {
        composeBO.export(instance, output, keepVariables).ifPresent(file -> {
            ConsoleHelper.success("Generated " + file);
            if (keepVariables) {
                ConsoleHelper.info("Values stay in " + instance.getEnvFile() + " and " + instance.getSecretsDirectory()
                        + ", which must exist where the file is used.");
            } else {
                ConsoleHelper.warn("The file contains all secrets of this deployment in plain text (readable by your user only). "
                        + "Do not commit or share it; use --keep-variables for a shareable version.");
            }
            ConsoleHelper.info("Bind mounts point to " + instance.getDirectory() + ", so use the file on this machine:");
            ConsoleHelper.command("docker compose -f " + file + " up -d");
        });
    }

    public static void noInstances(BaseFLNetDeploymentBO<?> bo) {
        ConsoleHelper.info("No " + bo.kind().displayName() + " is set up on this machine (" + bo.instancesDir() + ").");
        ConsoleHelper.info("Set one up with:");
        ConsoleHelper.command(bo.kind().command("init"));
    }

    // one line per instance, e.g. before asking for a name
    public static String summary(BaseFLNetDeployableInstance instance) {
        return String.format("%-12s %-40s ports %s", instance.getName(), instance.getAddress(),
                instance.getPorts().stream().map(String::valueOf).collect(Collectors.joining(", ")));
    }

    public static String names(List<? extends BaseFLNetDeployableInstance> all) {
        return all.stream().map(BaseFLNetDeployableInstance::getName).collect(Collectors.joining(", "));
    }
}
