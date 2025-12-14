package org.example.port;

import java.util.function.Consumer;

public interface AtTransport extends AutoCloseable {
    void open() throws Exception;
    void send(String command);
    void setLineListener(Consumer<String> listener);
}
