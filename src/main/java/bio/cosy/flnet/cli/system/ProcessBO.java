package bio.cosy.flnet.cli.system;

import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ConsoleHelper;
import bio.cosy.flnet.cli.helper.ProcessResult;
import jakarta.enterprise.context.ApplicationScoped;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The only place that starts programs (docker, kubectl, openssl); BOs decide what runs.
 */
@ApplicationScoped
public class ProcessBO {

    public int runInteractive(Path workingDir, List<String> command) {
        return waitFor(command, builder(workingDir, command).inheritIO());
    }

    // as runInteractive, a failure ends the command
    public void require(Path workingDir, List<String> command) {
        int code = runInteractive(workingDir, command);
        if (code != 0) {
            throw failed(command, code);
        }
    }


    // the caller creates the file, e.g. owner only for dumps
    public ProcessResult runToFile(Path workingDir, List<String> command, Path output) {
        return runCapturingErrors(command, builder(workingDir, command).redirectOutput(output.toFile()));
    }

    /**
     * A file as stdin, e.g. a dump into psql. Only errors reach the console.
     */
    public ProcessResult runFromFile(Path workingDir, List<String> command, Path input) {
        return runCapturingErrors(command, builder(workingDir, command).redirectInput(input.toFile())
                .redirectOutput(Redirect.DISCARD));
    }

    /**
     * Stdout of a command that is parsed, e.g. JSON; stderr goes to the console so warnings cannot break it.
     */
    public String capture(Path workingDir, List<String> command) {
        return capture(workingDir, command, null);
    }

    /**
     * As capture, with input as stdin, e.g. a manifest for 'kubectl apply -f -'.
     */
    public String capture(Path workingDir, List<String> command, String input) {
        try {
            Process process = builder(workingDir, command).redirectError(Redirect.INHERIT).start();
            // closed without input, so 'exec -i' cannot wait for it
            try (OutputStream stdin = process.getOutputStream()) {
                if (input != null) {
                    stdin.write(input.getBytes(StandardCharsets.UTF_8));
                }
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int code = process.waitFor();
            if (code != 0) {
                throw failed(command, code);
            }
            return output;
        } catch (IOException | InterruptedException e) {
            throw failure(command, e);
        }
    }

    /**
     * Stdout of from into stdin of to, e.g. tar into 'kubectl exec'.
     */
    public void pipe(Path workingDir, List<String> from, List<String> to) {
        try {
            List<Process> processes = ProcessBuilder.startPipeline(List.of(
                    builder(workingDir, from).redirectError(Redirect.INHERIT),
                    builder(workingDir, to).redirectOutput(Redirect.INHERIT).redirectError(Redirect.INHERIT)));
            for (int i = 0; i < processes.size(); i++) {
                int code = processes.get(i).waitFor();
                if (code != 0) {
                    throw failed(i == 0 ? from : to, code);
                }
            }
        } catch (IOException | InterruptedException e) {
            throw failure(from, e);
        }
    }

    private static ProcessBuilder builder(Path workingDir, List<String> command) {
        return new ProcessBuilder(command).directory(workingDir == null ? null : workingDir.toFile());
    }

    // stderr is read and then shown on the console, so a failure can name its reason
    private static ProcessResult runCapturingErrors(List<String> command, ProcessBuilder builder) {
        try {
            Process process = builder.redirectError(Redirect.PIPE).start();
            String error = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            ConsoleHelper.programError(error);
            return new ProcessResult(process.waitFor(), error);
        } catch (IOException | InterruptedException e) {
            throw failure(command, e);
        }
    }

    private static int waitFor(List<String> command, ProcessBuilder builder) {
        try {
            return builder.start().waitFor();
        } catch (IOException | InterruptedException e) {
            throw failure(command, e);
        }
    }

    // Ctrl+C ends the command quietly with its exit code
    public static CliException failed(List<String> command, int code) {
        if (code == CliException.ABORTED) {
            return CliException.aborted();
        }
        return new CliException("'" + String.join(" ", command) + "' failed with exit code " + code + ".", code);
    }

    private static CliException failure(List<String> command, Exception e) {
        if (e instanceof InterruptedException) {
            Thread.currentThread().interrupt();
            return CliException.aborted();
        }
        return new CliException("Could not run '" + command.get(0) + "': " + e.getMessage()
                + ". Run 'flnet doctor' to check your setup.", CliException.ENVIRONMENT);
    }

    public Optional<String> probe(String... command) {
        return output(command).map(out -> out.lines().findFirst().orElse("").strip());
    }

    public Optional<String> output(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            // wait first so a hanging program cannot block us; the outputs read here are a few lines
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return process.exitValue() == 0 ? Optional.of(output) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
