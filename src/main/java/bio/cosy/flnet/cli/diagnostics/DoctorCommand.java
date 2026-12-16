package bio.cosy.flnet.cli.diagnostics;

import bio.cosy.flnet.cli.helper.ConsoleColor;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.VersionProvider;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;

import java.util.Optional;
import java.util.concurrent.Callable;

@Command(name = "doctor", description = "Check that everything needed to run FL-Net is installed.")
public class DoctorCommand implements Callable<Integer> {

    @Inject
    ProcessBO processBO;


    @Override
    public Integer call() {
        ConsoleHelper.info("flnet " + VersionProvider.version());
        ConsoleHelper.blank();
        boolean req = required("docker", "missing", "needed to run platform and client", "docker", "--version");
        req &= required("docker compose", "missing", "v2 plugin, needed to run platform and client", "docker", "compose", "version", "--short");
        req &= required("docker daemon", "not reachable", "start Docker, and make sure your user may access it", "docker", "info", "--format", "{{.ServerVersion}}");
        optional("kubectl", "only for --runtime kubernetes", "kubectl", "version", "--client");
        optional("kubectl context", "cluster for --runtime kubernetes", "kubectl", "config", "current-context");
        optional("openssl", "only for 'flnet client certs'", "openssl", "version");
        optional("python3", "only for developing tools", "python3", "--version");
        ConsoleHelper.blank();
        if (req) {
            ConsoleHelper.print("All required prerequisites are met.", ConsoleColor.GREEN, true);
            return 0;
        }
        String error = ConsoleHelper.style("Some required prerequisites are missing.", ConsoleColor.RED, true);
        String info = ConsoleHelper.grayText("Install guide: https://docs.docker.com/engine/install/");
        ConsoleHelper.info(error + info);
        return 3;
    }

    private boolean required(String name, String failure, String purpose, String... command) {
        Optional<String> result = processBO.probe(command);
        String infoSymbol = result.isPresent() ? ConsoleHelper.successThick() : ConsoleHelper.failureX();
        String msg = result.filter(out -> !out.isEmpty()).orElse(failure);
        show(infoSymbol, name, msg, purpose);
        return result.isPresent();
    }

    private void optional(String name, String purpose, String... command) {
        Optional<String> result = processBO.probe(command);
        String infoSymbol = result.isPresent() ? ConsoleHelper.successThick() : ConsoleHelper.style("-", ConsoleColor.YELLOW);
        String msg = result.filter(out -> !out.isEmpty()).orElse("not found (optional)");
        show(infoSymbol, name, msg, purpose);
    }

    private void show(String mark, String name, String detail, String purpose) {
        ConsoleHelper.infof("%s %-15s %s  %s", mark, name, detail, ConsoleHelper.grayText(purpose));
    }
}
