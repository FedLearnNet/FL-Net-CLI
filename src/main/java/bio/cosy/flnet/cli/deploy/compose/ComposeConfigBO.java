package bio.cosy.flnet.cli.deploy.compose;

import bio.cosy.flnet.cli.base.deployment.BaseFLNetDeployableInstance;
import bio.cosy.flnet.cli.helper.JsonHelper;
import bio.cosy.flnet.cli.system.ProcessBO;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * The compose file of a deployment as compose resolves it ('docker compose config'), with variables filled in.
 */
@ApplicationScoped
public class ComposeConfigBO {

    @Inject
    ComposeBO composeBO;

    @Inject
    ProcessBO processBO;

    @Inject
    ObjectMapper objectMapper;

    public JsonNode config(BaseFLNetDeployableInstance instance) {
        String config = processBO.capture(instance.getDirectory(), composeBO.command(instance, List.of("config", "--format", "json")));
        return JsonHelper.read(objectMapper, config, "the output of 'docker compose config'");
    }

    // a map, or a list of KEY=value; read with JsonHelper.findEnv
    public JsonNode environment(BaseFLNetDeployableInstance instance, String service) {
        return config(instance).path("services").path(service).path("environment");
    }
}
