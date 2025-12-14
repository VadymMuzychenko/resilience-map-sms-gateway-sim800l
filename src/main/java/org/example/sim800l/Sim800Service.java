package org.example.sim800l;

import org.example.model.InboundMessage;
import org.example.port.AtTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class Sim800Service {
    private static final Logger log = LoggerFactory.getLogger(Sim800Service.class);
    public static final String SUBSTITUTE_CHAR = "\u001A"; // CTRL+Z
    private final AtTransport transport;
    private final String simPin;
    private final BlockingQueue<String> commandResponses = new LinkedBlockingQueue<>();
    private final BlockingQueue<InboundMessage> inboundMessages = new LinkedBlockingQueue<>();
    private volatile String pendingSmsHeader = null;

    public Sim800Service(AtTransport transport, String simPin) {
        this.transport = transport;
        this.simPin = simPin;
    }

    public void init() throws Exception {
        transport.setLineListener(this::routerLogic);
        transport.open();

        cmdExpect("AT", "OK");
        cmdExpect("ATE0", "OK");
        cmdExpect("AT+CMEE=2", "OK");
        if (!isCpinReady()) {
            cmdExpect("AT+CPIN=\"" + simPin + "\"", "SMS Ready");
        }
        cmdExpect("AT+CMGF=1", "OK");        // TEXT mode
        cmdExpect("AT+CSCS=\"GSM\"", "OK");
        cmdExpect("AT+CNMI=2,2,0,0,0", "OK"); // миттєвий +CMT
        log.info("Modem initialized!");
    }

    private void cmdExpect(String cmd, String expected) throws Exception {
        final long timeoutMs = 10000;
        sendCommand(cmd);
        log.info("send command: {}", cmd);

        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String line = commandResponses.poll(500, TimeUnit.MILLISECONDS);
            if (line == null) {
                continue;
            }
            if (line.contains(expected))
                return;

            if (line.startsWith("+CME ERROR") || line.startsWith("+CMS ERROR")
                    || line.startsWith("ERROR") || line.contains("ERROR")) {
                throw new IllegalStateException("Modem error: " + line + " for cmd=" + cmd);
            }
        }

        throw new IllegalStateException("Timeout waiting for '" + expected + "' after cmd=" + cmd);
    }


    private void routerLogic(String line) {
        log.info("raw: {}", line);

        if (pendingSmsHeader != null) {
            InboundMessage msg = InboundMessage.fromTextUrc(pendingSmsHeader, line);
            inboundMessages.offer(msg);
            log.info("New SMS captured: {}", msg);
            pendingSmsHeader = null;
            return;
        }

        if (line.startsWith("+CMT:")) {
            pendingSmsHeader = line; // очікування наступного рядка, який є тілом SMS
            return;
        }

        commandResponses.offer(line);
    }

    public void sendCommand(String cmd) {
        log.info("CMD > {}", cmd);
        commandResponses.clear();
        transport.send(cmd);
    }

    public InboundMessage takeInboundSms() throws InterruptedException {
        return inboundMessages.take();
    }

    public String takeCommandResponse() throws InterruptedException {
        return commandResponses.take();
    }


    private boolean isCpinReady() throws Exception {
        final long timeoutMs = 5000;
        boolean getAnswer = false;
        boolean isCpinReady = false;
        boolean getOk = false;
        sendCommand("AT+CPIN?");
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String line = commandResponses.poll(500, TimeUnit.MILLISECONDS);
            if (line == null) {
                continue;
            }
            if (line.startsWith("+CPIN: READY")) {
                isCpinReady = true;
                getAnswer = true;
            } else if (line.startsWith("+CPIN: SIM PIN")) {
                isCpinReady = false;
                getAnswer = true;
            }
            if (line.startsWith("OK")) {
                getOk = true;
            }
            if (getAnswer && isCpinReady && getOk) {
                break;
            }
        }
        return isCpinReady;
    }

    public void sendSmsText(String to, String text) throws Exception {
        cmdExpect("AT+CMGS=\"" + to + "\"", ">");
        sendCommand(text + SUBSTITUTE_CHAR);
        expectWithin(Duration.ofSeconds(30), "OK", "+CMGS:");
        log.info("SMS sent to {}", to);
    }

    private void expectWithin(Duration timeout, String... anyOf) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        while (System.currentTimeMillis() < deadline) {
            String line = takeCommandResponse();
            for (String ok : anyOf)
                if (line.contains(ok))
                    return;
            if (line.startsWith("ERROR") || line.startsWith("+CMS ERROR"))
                throw new IllegalStateException(line);
        }
        throw new IllegalStateException("Timeout waiting for " + String.join(" or ", anyOf));
    }

}
