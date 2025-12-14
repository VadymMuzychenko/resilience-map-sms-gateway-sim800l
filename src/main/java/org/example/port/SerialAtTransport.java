package org.example.port;

import com.fazecast.jSerialComm.SerialPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

public class SerialAtTransport implements AtTransport {
    private static final Logger log = LoggerFactory.getLogger(SerialAtTransport.class);
    private final SerialPort port;
    private Consumer<String> listener;
    private Thread readerThread;
    private volatile boolean running;

    public SerialAtTransport(String portName, int baud) {
        port = SerialPort.getCommPort(portName);
        port.setBaudRate(baud);
        port.setNumDataBits(8);
        port.setNumStopBits(SerialPort.ONE_STOP_BIT);
        port.setParity(SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_BLOCKING, 1000, 1000);
        if (!port.openPort())
            throw new IllegalStateException("Cannot open " + portName);
    }

    @Override
    public void setLineListener(Consumer<String> listener) {
        this.listener = listener;
    }

    @Override
    public void open() {
        if (!port.openPort()) throw new RuntimeException("Busy port is not open");
        running = true;
        readerThread = new Thread(this::readLoop, "serial-reader");
        readerThread.start();
    }

    @Override
    public void send(String command) {
        byte[] data = (command + "\r").getBytes(StandardCharsets.US_ASCII);
        port.writeBytes(data, data.length);
    }

    private void readLoop() {
        byte[] buf = new byte[1024];
        StringBuilder sb = new StringBuilder();
        while (running) {
            int n = port.readBytes(buf, buf.length);
            if (n > 0) {
                String s = new String(buf, 0, n, StandardCharsets.US_ASCII);
                sb.append(s);
                log.info("sb: {}", sb);
                int idx;
                while ((idx = sb.indexOf("\r\n")) >= 0) {
                    String line = sb.substring(0, idx);
                    sb.delete(0, idx + 2);
                    log.info("line: {}", line);
                    if (!line.isEmpty() && listener != null) {
                        listener.accept(line);
                    }
                }

                String remaining = sb.toString().trim();
                if (remaining.equals(">")) {
                    int promptIdx = s.indexOf(">");
                    sb.delete(0, promptIdx + 1);
                    log.info("RX PROMPT: >");
                    if (listener != null) {
                        listener.accept(">");
                    }

                }
            }
        }
    }

    @Override
    public void close() {
        running = false;
        if (port.isOpen()) port.closePort();
    }
}
