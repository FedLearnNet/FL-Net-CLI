package bio.cosy.flnet.cli.helper;

import org.eclipse.microprofile.config.ConfigProvider;
import picocli.CommandLine.IVersionProvider;

import java.util.Optional;

public class VersionProvider implements IVersionProvider {

    public static String version() {
        return ConfigProvider.getConfig().getOptionalValue("quarkus.application.version", String.class).orElse("unknown");
    }

    // the release this flnet is or leads to, e.g. 1.3.0 for 1.3.0.dev
    public static Optional<ReleaseVersion> release() {
        return ReleaseVersion.parse(version()).map(ReleaseVersion::release);
    }

    @Override
    public String[] getVersion() {
        return new String[]{"flnet " + version(), "${os.name} ${os.arch}, Java ${java.version}"};
    }
}
