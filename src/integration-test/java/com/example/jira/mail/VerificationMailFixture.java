package com.example.jira.mail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** Máy chủ SMTP và hộp thư đọc OTP chỉ bind loopback trong integration test. */
@TestConfiguration
public class VerificationMailFixture implements AutoCloseable {
    private static final Pattern CODE = Pattern.compile("\\b[0-9]{6}\\b");
    private static final Pattern INVITATION = Pattern.compile("https?://[^\\s]+/app/invitations/[0-9a-f-]+#token=[A-Za-z0-9_-]{43}");
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<String>> codes = new ConcurrentHashMap<>();
    private final HttpServer server;
    private final ServerSocket smtp = new ServerSocket();
    private final java.util.concurrent.ExecutorService receiver = Executors.newSingleThreadExecutor();

    public VerificationMailFixture() throws Exception {
        var json = new ObjectMapper();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        smtp.bind(new InetSocketAddress("127.0.0.1", 0));
        receiver.submit(this::receiveMail);
        server.createContext("/test-mail", exchange -> {
            try (exchange) {
                String email = URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
                byte[] body = json.writeValueAsBytes(codes.getOrDefault(email, new CopyOnWriteArrayList<>()));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
    }

    @Bean JavaMailSenderImpl verificationSmtpClient() {
        var client = new JavaMailSenderImpl();
        client.setHost("127.0.0.1");
        client.setPort(smtp.getLocalPort());
        client.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", "3000");
        client.getJavaMailProperties().setProperty("mail.smtp.timeout", "3000");
        return client;
    }

    private void receiveMail() {
        while (!smtp.isClosed()) {
            try (Socket client = smtp.accept()) {
                readMessage(client);
            } catch (Exception failure) {
                if (!smtp.isClosed()) throw new IllegalStateException("SMTP test fixture failed", failure);
            }
        }
    }

    private void readMessage(Socket client) throws Exception {
        client.setSoTimeout(5000);
        var input = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1));
        var output = new BufferedWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.US_ASCII));
        reply(output, "220 localhost test SMTP");
        String recipient = null;
        for (String line; (line = input.readLine()) != null;) {
            String command = line.toUpperCase(Locale.ROOT);
            if (command.startsWith("RCPT TO:")) {
                recipient = line.substring(line.indexOf('<') + 1, line.indexOf('>'));
            } else if (command.equals("DATA")) {
                reply(output, "354 End with a dot");
                var body = new StringBuilder();
                while ((line = input.readLine()) != null && !line.equals(".")) {
                    body.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
                }
                var mime = new MimeMessage(Session.getInstance(new Properties()),
                        new ByteArrayInputStream(body.toString().getBytes(StandardCharsets.ISO_8859_1)));
                var text = (String) mime.getContent();
                var match = text.contains("/app/invitations/") ? INVITATION.matcher(text) : CODE.matcher(text);
                if (recipient == null || !match.find()) {
                    reply(output, "550 Missing recipient or verification content");
                    continue;
                }
                codes.computeIfAbsent(recipient, ignored -> new CopyOnWriteArrayList<>()).add(match.group());
                // Nhận nội dung rồi đóng kết nối trước phản hồi DATA để kiểm trạng thái giao thư không chắc chắn.
                if (recipient.startsWith("unknown-")) return;
            } else if (command.equals("QUIT")) {
                reply(output, "221 Bye");
                return;
            }
            reply(output, "250 OK");
        }
    }

    private static void reply(BufferedWriter output, String message) throws IOException {
        output.write(message + "\r\n");
        output.flush();
    }

    public String base() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    public String awaitCode(String email, int number) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while (System.nanoTime() < deadline) {
            var sent = codes.get(email);
            if (sent != null && sent.size() >= number) return sent.get(number - 1);
            Thread.sleep(50);
        }
        throw new AssertionError("Test SMTP did not receive expected message");
    }

    @Override public void close() throws IOException {
        server.stop(0);
        try { smtp.close(); }
        finally { receiver.shutdownNow(); }
    }
}
