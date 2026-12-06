package com.example.jira.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

final class SmtpMailSender implements MailSender {
    private final JavaMailSender sender;
    private final String senderAddress;
    private final String senderName;
    private volatile boolean authenticationFailed;

    SmtpMailSender(JavaMailSender sender, String senderAddress, String senderName) {
        MailMessage.requireAddress(senderAddress);
        if (senderName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Tên người gửi SMTP không hợp lệ");
        }
        this.sender = sender;
        this.senderAddress = senderAddress;
        this.senderName = senderName;
    }

    @Override public boolean ready() { return !authenticationFailed; }

    @Override
    public Result send(MailMessage message, BooleanSupplier canDispatch) {
        if (!ready()) return Result.failed(Code.MAIL_REAUTH);

        MimeMessage mime;
        try {
            mime = sender.createMimeMessage();
            var mail = new MimeMessageHelper(mime, StandardCharsets.UTF_8.name());
            mail.setFrom(senderAddress, senderName);
            mail.setTo(message.recipient());
            mail.setSubject(message.subject());
            mail.setText(message.text(), false);
        } catch (MessagingException | UnsupportedEncodingException | MailException invalid) {
            return Result.failed(Code.INVALID_PAYLOAD);
        }

        if (!canDispatch.getAsBoolean()) return Result.failed(Code.INELIGIBLE);
        try {
            sender.send(mime);
        } catch (MailAuthenticationException rejected) {
            authenticationFailed = true;
            return Result.failed(Code.MAIL_REAUTH);
        } catch (MailException uncertain) {
            // Mất kết nối sau DATA có thể xảy ra sau khi SMTP đã nhận thư.
            return Result.unknown();
        }

        try { return Result.accepted(mime.getMessageID()); }
        catch (MessagingException ignored) { return Result.accepted(null); }
    }
}
