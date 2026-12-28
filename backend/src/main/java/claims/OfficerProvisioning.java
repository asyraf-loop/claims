package claims;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.Console;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;

@Configuration
@Profile("account-admin")
class OfficerProvisioning {
    record OfficerEmail(@NotBlank @Email @Size(max = 254) String address) {}

    @Bean
    ApplicationRunner provisionOfficer(Accounts accounts, Validator validator, TransactionTemplate transaction, OfficerMfa mfa) {
        return args -> {
            if (args.containsOption("reset-officer-mfa")) {
                mfa.reset(option(args.getOptionValues("reset-officer-mfa"), "reset-officer-mfa"));
                return;
            }
            if (args.containsOption("grant-staff-admin")) {
                accounts.grantStaffAdmin(option(args.getOptionValues("grant-staff-admin"), "grant-staff-admin"));
                return;
            }
            var email = new OfficerEmail(option(args.getOptionValues("officer-email"), "officer-email"));
            if (!validator.validate(email).isEmpty()) {
                throw new IllegalArgumentException("Supply a valid officer email address.");
            }
            if (args.containsOption("prompt-officer-password")) {
                if (!args.getOptionValues("prompt-officer-password").isEmpty() || args.containsOption("activation-file")) {
                    throw new IllegalArgumentException("Use --prompt-officer-password by itself for password entry.");
                }
                setOfficerPassword(accounts, transaction, email.address());
                return;
            }
            Path file = Path.of(option(args.getOptionValues("activation-file"), "activation-file")).toAbsolutePath().normalize();
            Files.createDirectories(file.getParent());
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            try {
                transaction.executeWithoutResult(status -> {
                    String code = accounts.provisionOfficer(email.address());
                    try {
                        Files.writeString(file, code + System.lineSeparator());
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                });
            } catch (RuntimeException failure) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
            System.out.println("Officer activation file: " + file);
        };
    }

    private static void setOfficerPassword(Accounts accounts, TransactionTemplate transaction, String email) {
        Console console = System.console();
        if (console == null) {
            throw new IllegalArgumentException("Run --prompt-officer-password in an interactive terminal.");
        }
        char[] password = console.readPassword("New officer password: ");
        if (password == null) throw new IllegalArgumentException("Password entry was cancelled.");
        char[] confirmation = null;
        try {
            confirmation = console.readPassword("Confirm officer password: ");
            if (!Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("The passwords do not match.");
            }
            String recovery = transaction.execute(status -> accounts.provisionOfficerWithPassword(email, new String(password)));
            console.printf("Officer account ready for sign-in. Save this recovery code privately:%n%s%n", recovery);
        } finally {
            Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }

    private static String option(List<String> values, String option) {
        if (values == null || values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("Supply a single --" + option + " value.");
        }
        return values.getFirst().strip();
    }
}
