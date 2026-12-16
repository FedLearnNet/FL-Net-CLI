package bio.cosy.flnet.cli.deploy.bundle;

import lombok.Value;

import java.util.List;

@Value
public class InstallResult {
    List<String> written;
    List<String> kept;

    public String summary() {
        return "Deployment files: " + written.size() + " written, " + kept.size() + " kept"
                + (kept.isEmpty() ? "" : " (use --refresh-files to overwrite)");
    }
}
