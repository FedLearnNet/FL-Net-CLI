package bio.cosy.flnet.cli.helper;

import bio.cosy.flnet.cli.base.deployment.FLNetClientDeployment;
import bio.cosy.flnet.cli.base.deployment.FLNetPlatformDeployment;
import bio.cosy.flnet.cli.client.CertificateConfig;
import org.junit.jupiter.api.Test;

import static bio.cosy.flnet.cli.base.TestValidator.VALIDATOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PrompterRuleTest {

    private final Prompter prompter = prompter();

    @Test
    void aPortNeedsANumberInRange() {
        PromptValidator port = prompter.rule(new FLNetClientDeployment(), "port");
        assertEquals("'abc' is not a whole number.", port.apply("abc"));
        assertEquals("Ports must be between 1 and 65535.", port.apply("70000"));
        assertEquals("Ports must be between 1 and 65535.", prompter.rule(new FLNetPlatformDeployment(), "relayPort").apply("0"));
        assertNull(port.apply(" 8080 "));
        assertNull(port.apply("1"));
        assertNull(port.apply("65535"));
        assertEquals("Ports must be between 1 and 65535.", port.apply("65536"));
    }

    @Test
    void theBindAddressIsLocalhostOrIpv4() {
        PromptValidator bindIp = prompter.rule(new FLNetPlatformDeployment(), "bindIp");
        assertNull(bindIp.apply("localhost"));
        assertNull(bindIp.apply("0.0.0.0"));
        assertEquals("The bind address must be 'localhost' or an IPv4 address (e.g. 127.0.0.1 or 0.0.0.0).", bindIp.apply("010.0.0.1"));
    }

    @Test
    void minimumsComeFromTheModel() {
        assertEquals("The query retry time cannot be negative.", prompter.rule(new FLNetClientDeployment(), "queryRetryTime").apply("-1"));
        assertEquals("At least one client is required to start a learning.", prompter.rule(new FLNetPlatformDeployment(), "minClients").apply("0"));
        assertEquals("Certificates must be valid for at least one day.", prompter.rule(new CertificateConfig(), "days").apply("0"));
        assertNull(prompter.rule(new CertificateConfig(), "country").apply(""));
        assertEquals("Use exactly two letters, e.g. DE.", prompter.rule(new CertificateConfig(), "country").apply("DEU"));
    }

    @Test
    void andReturnsTheFirstError() {
        PromptValidator rule = prompter.rule(new FLNetClientDeployment(), "port").and(value -> "taken");
        assertEquals("'x' is not a whole number.", rule.apply("x"));
        assertEquals("taken", rule.apply("80"));
    }

    private static Prompter prompter() {
        Prompter prompter = new Prompter();
        prompter.validator = VALIDATOR;
        return prompter;
    }
}
