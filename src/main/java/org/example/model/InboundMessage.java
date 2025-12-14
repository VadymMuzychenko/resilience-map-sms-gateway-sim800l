package org.example.model;

public record InboundMessage(String from, String timestamp, String text) {
    public static InboundMessage fromTextUrc(String header, String body) {
        // header: +CMT: "+380XXXXXXXXX",,"25/11/30,21:28:00+08"
        String from = header.replaceAll(".*\"(\\+?\\d+)\".*", "$1");
        String ts = header.replaceAll(".*,\\s*\".*?\",\\s*\"(\\d\\d/\\d\\d/\\d\\d,\\d\\d:\\d\\d:\\d\\d[+-]\\d\\d)\"", "$1");
        return new InboundMessage(from, ts, body);
    }
}
