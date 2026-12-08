package bio.cosy.flnet.cli.deploy.config;

import lombok.Getter;
import lombok.Setter;
import picocli.CommandLine.Option;


@Getter
@Setter
public abstract class BaseDeploymentConfig {

    public static final String SMTP_PASSWORD_ENV = "FLNET_SMTP_PASSWORD";

    @Option(names = "--image-tag", paramLabel = "<tag>", description = "Image tag. Default: this CLI's version, staging for develop builds.")
    private String imageTag;

    @Option(names = "--frontend-image", paramLabel = "<image>",
            description = "Override the frontend image (derived from the network or domain by default).")
    private String frontendImage;

    @Option(names = "--smtp-host", paramLabel = "<host>",
            description = "SMTP server for the Keycloak mails, e.g. smtp.example.org. Default: none (or the existing setting).")
    private String smtpHost;

    @Option(names = "--no-smtp", description = "Remove the SMTP server.")
    private boolean noSmtp;

    @Option(names = "--smtp-tls", paramLabel = "<mode>",
            description = "SMTP encryption: starttls, ssl or none. Default: starttls.")
    private String smtpTls;

    @Option(names = "--smtp-port", paramLabel = "<port>", description = "SMTP port. Default: 587 (starttls), 465 (ssl), 25 (none).")
    private Integer smtpPort;

    @Option(names = "--smtp-from", paramLabel = "<address>", description = "Sender address. Default: noreply@<domain>.")
    private String smtpFrom;

    @Option(names = "--smtp-user", paramLabel = "<user>",
            description = "SMTP login, '-' for a server without authentication. Default: the sender address. "
                    + "The password is asked, or taken from $" + SMTP_PASSWORD_ENV + ".")
    private String smtpUser;
}
