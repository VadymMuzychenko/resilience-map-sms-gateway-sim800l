package org.example.port;

import org.example.sim800l.Sim800Service;

import java.util.Scanner;
import java.util.function.Consumer;

public class ConsoleMockTransport implements AtTransport {
    private Consumer<String> listener;
    private final Thread inputThread;
    private volatile boolean running = true;

    public ConsoleMockTransport() {
        this.inputThread = new Thread(this::consoleLoop, "console-mock");
    }

    @Override
    public void open() {
        System.out.println("=== MOCK MODEM STARTED ===");
        System.out.println(" 1. Пиши 'OK', щоб відповісти на команди.");
        System.out.println(" 2. Пиши '#sms НОМЕР(з +) ТЕКСТ', щоб емулювати вхідне SMS.");
        System.out.println("Приклад: #sms +380XXXXXXXXX Текст повідомлення");
        System.out.println("==========================");
        inputThread.start();
    }

    @Override
    public void send(String command) {
        System.out.println("[APP -> MODEM]: " + command);
        simulateOutboundSms(command);
        simulateInitialization(command);
    }

    private void simulateOutboundSms(String command) {
        if (command.startsWith("AT+CMGS=")) {
            listener.accept(">");
        }
        if (command.endsWith(Sim800Service.SUBSTITUTE_CHAR)) {
            listener.accept("+CMGS:");
            listener.accept("OK");
        }
    }

    private void simulateInitialization(String command) {
        if (command.equals("AT")) {
            listener.accept("OK");
        }
        if (command.equals("ATE0")) {
            listener.accept("OK");
        }
        if (command.equals("AT+CMEE=2")) {
            listener.accept("OK");
        }
        if (command.equals("AT+CPIN?")) {
            listener.accept("+CPIN: READY");
            listener.accept("OK");
        }
        if (command.startsWith("AT+CPIN=")) {
            listener.accept("READY");
        }
        if (command.equals("AT+CMGF=1")) {
            listener.accept("OK");
        }
        if (command.startsWith("AT+CSCS=")) {
            listener.accept("OK");
        }
        if (command.startsWith("AT+CNMI")) {
            listener.accept("OK");
        }
    }

    @Override
    public void setLineListener(Consumer<String> listener) {
        this.listener = listener;
    }

    private void consoleLoop() {
        Scanner scanner = new Scanner(System.in);
        while (running && scanner.hasNextLine()) {
            String input = scanner.nextLine().trim();
            if (input.isEmpty() || listener == null) continue;

            if (input.startsWith("#sms ")) {
                String[] parts = input.split("\\s+", 3);

                if (parts.length == 3) {
                    String phone = parts[1];
                    String text = parts[2];
                    simulateIncomingSms(phone, text);
                } else {
                    System.out.println(">>> [MOCK] Помилка формату! Використовуйте: #sms +380XXXXXXXXX Текст повідомлення");
                }
            } else {
                // System.out.println("[MODEM >> APP]: " + input);
                listener.accept(input);
            }
        }
    }

    private void simulateIncomingSms(String phone, String text) {
        String header = "+CMT: \""+ phone +"\",,\"24/05/20,12:00:00+12\"";

        System.out.println(">>> (Emulating SMS Header: " + header + ")");
        listener.accept(header);
        System.out.println(">>> (Emulating SMS Body: " + text + ")");
        listener.accept(text);
    }

    @Override
    public void close() {
        running = false;
    }
}