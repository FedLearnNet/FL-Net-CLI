package bio.cosy.flnet.cli.deploy.bundle;

import lombok.Value;

import java.util.ArrayList;
import java.util.List;

@Value
public class InstallResult {
    List<String> written;
    List<String> kept;

    public InstallResult and(InstallResult other) {
        List<String> allWritten = new ArrayList<>(written);
        allWritten.addAll(other.written);
        List<String> allKept = new ArrayList<>(kept);
        allKept.addAll(other.kept);
        return new InstallResult(allWritten, allKept);
    }

    public String summary() {
        return "Deployment files: " + written.size() + " written, " + kept.size() + " kept"
                + (kept.isEmpty() ? "" : " (use --refresh-files to overwrite)");
    }
}
