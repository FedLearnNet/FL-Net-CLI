package bio.cosy.flnet.cli.update;

import bio.cosy.flnet.cli.config.FLNetCliConfig;
import bio.cosy.flnet.cli.helper.CliException;
import bio.cosy.flnet.cli.helper.ReleaseVersion;
import bio.cosy.flnet.cli.helper.VersionProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class UpdateBO {

    @Inject
    FLNetCliConfig config;

    @Inject
    ObjectMapper objectMapper;

    public static Optional<ReleaseVersion> newer(List<ReleaseVersion> releases, Optional<ReleaseVersion> current, boolean includeCandidates) {
        boolean candidates = includeCandidates || current.map(v -> !v.isRelease()).orElse(false);
        return releases.stream()
                .filter(release -> candidates || release.isRelease())
                .filter(release -> current.map(v -> release.compareTo(v) > 0).orElse(true))
                .max(Comparator.naturalOrder());
    }

    public List<ReleaseVersion> releases() {
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.update().releasesUrl() + "?per_page=100"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "flnet/" + VersionProvider.version())
                .GET()
                .build();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new CliException("Could not read the releases from " + config.update().releasesUrl()
                        + " (HTTP " + response.statusCode() + ").", CliException.ENVIRONMENT);
            }
            return parse(objectMapper.readTree(response.body()));
        } catch (JacksonException | IOException e) {
            throw new CliException("Could not reach " + config.update().releasesUrl() + ": " + e.getMessage(),
                    CliException.ENVIRONMENT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw CliException.aborted();
        }
    }

    static List<ReleaseVersion> parse(JsonNode json) {
        List<ReleaseVersion> releases = new ArrayList<>();
        for (JsonNode node : json) {
            if (node.path("draft").asBoolean(false)) {
                continue;
            }
            ReleaseVersion.parse(node.path("tag_name").asString(null))
                    .ifPresent(releases::add);
        }
        return releases;
    }
}
