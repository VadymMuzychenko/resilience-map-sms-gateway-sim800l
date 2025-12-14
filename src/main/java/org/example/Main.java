package org.example;


import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.cdimascio.dotenv.Dotenv;
import org.example.model.InboundMessage;
import org.example.amqp.AmqpClient;
import org.example.model.OutboundMessage;
import org.example.port.AtTransport;
import org.example.port.ConsoleMockTransport;
import org.example.port.SerialAtTransport;
import org.example.sim800l.Sim800Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class Main {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {

        Dotenv dotenv = Dotenv.configure().ignoreIfMissing().load();
        String amqpUrl = dotenv.get("AMQP_URL", "amqp://user:password@localhost:5672/%2F");
        String port = dotenv.get("MODEM_PORT", "COM5");
        String simPin = dotenv.get("SIM_PIN", "");
        int baud = Integer.parseInt(dotenv.get("MODEM_BAUD", "9600"));
        boolean isDevMode = Boolean.parseBoolean(dotenv.get("DEV_MODE", "true"));

        ObjectMapper om = new ObjectMapper();
        ExecutorService pool = Executors.newFixedThreadPool(3);

        AtTransport transport = isDevMode
                ? new ConsoleMockTransport()
                : new SerialAtTransport(port, baud);
        Sim800Service modem = new Sim800Service(transport, simPin);
        log.info("Starting SMS adapter with port={} baud={} amqp={}", port, baud, amqpUrl);

        try (transport; AmqpClient amqpClient = new AmqpClient(amqpUrl)) {
            initModemWithRetries(modem, 3, Duration.ofSeconds(5));
            pool.submit(() -> runInboundLoop(modem, om, amqpClient));
            pool.submit(() -> runOutboundLoop(amqpClient, om, modem));
            setupShutdownHook(pool);

            Thread.currentThread().join(); // тримає процес живим
        } catch (Exception e) {
            log.error("Error: {}", e.getMessage(), e);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void setupShutdownHook(ExecutorService pool) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutdown requested");
            pool.shutdownNow();
            try {
                if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
                    log.warn("Forcing shutdown");
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }));
    }

    private static void runOutboundLoop(AmqpClient amqpClient, ObjectMapper om, Sim800Service modem) {
        try {
            amqpClient.consumeOutbound(json -> {
                try {
                    OutboundMessage msg = om.readValue(json, OutboundMessage.class);
                    modem.sendSmsText(msg.to(), msg.text());
                    log.info("Outbound sent to {}", msg.to());
                } catch (Exception sendErr) {
                    log.error("Failed to send outbound SMS: {}", json, sendErr);
                    throw new RuntimeException(sendErr);
                }
            });

            // Keep-Alive loop
            while (!Thread.currentThread().isInterrupted()) {
                sleepQuietly(1000);
            }
        } catch (Exception e) {
            log.error("Outbound consumer error", e);
        }
    }

    private static void runInboundLoop(Sim800Service modem, ObjectMapper om, AmqpClient amqpClient) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                InboundMessage sms = modem.takeInboundSms();
                String json = om.writeValueAsString(Map.of(
                        "id", "modemA-" + System.currentTimeMillis(),
                        "from", sms.from(),
                        "timestamp", sms.timestamp(),
                        "text", sms.text()
                ));
                amqpClient.publishInbound(json);
                log.info("Inbound published from {}", sms.from());

            } catch (Exception e) {
                log.error("Inbound loop error", e);
                sleepQuietly(2000);
            }
        }
    }


    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private static void initModemWithRetries(Sim800Service modem, int maxRetries, Duration pause) throws Exception {
        int attempt = 0;
        while (true) {
            try {
                modem.init();
                return;
            } catch (Exception e) {
                attempt++;
                if (attempt >= maxRetries) throw e;
                Thread.sleep(pause.toMillis());
            }
        }
    }
}

