package com.acme.ecommerce.notification.infrastructure.mail;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

/**
 * SOLO para tests: arranca un Mailpit DE VERDAD (la misma oficina de correos de juguete que el laboratorio, misma
 * versión) y le dice a Quarkus que entregue ahí, por SMTP, en vez de usar el cartero simulado.
 * Lo usa {@link RealSmtpRefundEmailTest} con @WithTestResource: Quarkus arranca la aplicación de nuevo, SOLO para esa
 * clase de test, con esta configuración. Los demás tests siguen con el cartero simulado (MockMailbox).
 */
public class MailpitTestResource implements QuarkusTestResourceLifecycleManager {

    private static final int SMTP_PORT = 1025;
    private static final int WEB_PORT = 8025;

    private GenericContainer<?> mailpit;

    @Override
    public Map<String, String> start() {
        mailpit = new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.34.1"))
                .withEnv("MP_DISABLE_VERSION_CHECK", "true")      // que no pregunte a Internet
                .withExposedPorts(SMTP_PORT, WEB_PORT)
                .waitingFor(Wait.forHttp("/api/v1/info").forPort(WEB_PORT));
        mailpit.start();
        return Map.of(
                // El cartero DE VERDAD (no el simulado), apuntando a este Mailpit. Docker elige los puertos de fuera.
                "quarkus.mailer.mock", "false",
                "quarkus.mailer.host", mailpit.getHost(),
                "quarkus.mailer.port", String.valueOf(mailpit.getMappedPort(SMTP_PORT)),
                // Para que el test sepa dónde mirar la bandeja (la API web de Mailpit).
                "test.mailpit.api", "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(WEB_PORT) + "/api/v1");
    }

    @Override
    public void stop() {
        if (mailpit != null) {
            mailpit.stop();
        }
    }
}
