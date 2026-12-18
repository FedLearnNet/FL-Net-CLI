package bio.cosy.flnet.cli.deploy.compose;

import picocli.CommandLine.Parameters;

import java.util.ArrayList;
import java.util.List;

public class ServiceOptions {

    @Parameters(paramLabel = "<service>", arity = "0..*", description = "Only these services (see 'status').")
    public List<String> services = new ArrayList<>();
}
