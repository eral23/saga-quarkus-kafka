package com.acme.ecommerce.notification.infrastructure.mail;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

/** Inicia un servidor SMTP Mailpit para las pruebas con envío real de correo. */
public class MailpitTestResource implements QuarkusTestResourceLifecycleManager {

    private static final int SMTP_PORT = 1025;
    private static final int WEB_PORT = 8025;

    private GenericContainer<?> mailpit;

    @Override
    public Map<String, String> start() {
        mailpit = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.34.1"))
                .withEnv("MP_DISABLE_VERSION_CHECK", "true")
                .withExposedPorts(SMTP_PORT, WEB_PORT)
                .waitingFor(Wait.forHttp("/api/v1/info").forPort(WEB_PORT));
        mailpit.start();
        return Map.of(
                // Envío real por SMTP hacia Mailpit.
                "quarkus.mailer.mock", "false",
                "quarkus.mailer.host", mailpit.getHost(),
                "quarkus.mailer.port", String.valueOf(mailpit.getMappedPort(SMTP_PORT)),
                // URL de la API de Mailpit.
                "test.mailpit.api", "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(WEB_PORT) + "/api/v1");
    }

    @Override
    public void stop() {
        if (mailpit != null) {
            mailpit.stop();
        }
    }
}
