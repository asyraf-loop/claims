package claims;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

@Component
class AccountMail {
    private final MailSender sender;
    private final String from;

    AccountMail(ObjectProvider<MailSender> sender, @Value("${claims.mail.from:}") String from) {
        this.sender = sender.getIfAvailable();
        this.from = from;
    }

    boolean available() { return sender != null && !from.isBlank(); }

    void send(String recipient, String subject, String text) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(text);
        sender.send(message);
    }
}
