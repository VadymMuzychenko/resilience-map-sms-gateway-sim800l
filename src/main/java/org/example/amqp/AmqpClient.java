package org.example.amqp;


import com.rabbitmq.client.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;

public class AmqpClient implements AutoCloseable {
    private final Connection conn;
    private final Channel ch;

    public AmqpClient(String uri) throws Exception {
        ConnectionFactory f = new ConnectionFactory();
        f.setUri(uri);
        this.conn = f.newConnection("sms-adapter");
        this.ch = conn.createChannel();
        ch.exchangeDeclare("sms.direct", BuiltinExchangeType.DIRECT, true);
        ch.queueDeclare("sms.inbound", true, false, false, Map.of());
        ch.queueDeclare("sms.outbound", true, false, false, Map.of("x-dead-letter-exchange", "sms.dlx"));
        ch.exchangeDeclare("sms.dlx", BuiltinExchangeType.DIRECT, true);
        ch.queueDeclare("sms.outbound.dlq", true, false, false, Map.of());
        ch.queueBind("sms.inbound", "sms.direct", "inbound");
        ch.queueBind("sms.outbound", "sms.direct", "outbound");
        ch.queueBind("sms.outbound.dlq", "sms.dlx", "outbound");
    }

    public void publishInbound(String json) throws Exception {
        AMQP.BasicProperties props = new AMQP.BasicProperties.Builder()
                .contentType("application/json")
                .deliveryMode(2) // persistent
                .build();
        ch.basicPublish("sms.direct", "inbound", props, json.getBytes(StandardCharsets.UTF_8));
    }

    public void consumeOutbound(java.util.function.Consumer<String> handler) throws Exception {
        ch.basicQos(1);
        ch.basicConsume("sms.outbound", false, (tag, delivery) -> {
            String body = new String(delivery.getBody(), StandardCharsets.UTF_8);
            try {
                handler.accept(body);
                ch.basicAck(delivery.getEnvelope().getDeliveryTag(), false);
            } catch (Exception e) {
                ch.basicNack(delivery.getEnvelope().getDeliveryTag(), false, false);
            }
        }, tag -> {
        });
    }

    @Override
    public void close() throws Exception {
        ch.close();
        conn.close();
    }
}

