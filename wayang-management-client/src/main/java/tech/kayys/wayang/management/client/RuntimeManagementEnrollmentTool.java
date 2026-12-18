package tech.kayys.wayang.management.client;

import static tech.kayys.wayang.management.client.ManagementContracts.EnrollRequest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Operator-invoked enrollment and credential installation helper.
 *
 * <p>Enrollment tokens and rotated registration bearers are read from stdin, never command-line
 * arguments or environment variables. Enrollment is deliberately attempted once; an I/O failure
 * after submission is an ambiguous outcome and must be resolved by an operator.</p>
 */
public final class RuntimeManagementEnrollmentTool {
    private RuntimeManagementEnrollmentTool() {}

    public static void main(String[] args) {
        System.exit(run(args, System.in, System.out, System.err));
    }

    static int run(String[] args, InputStream input, java.io.PrintStream out, java.io.PrintStream err) {
        try {
            if (args.length == 0) throw new IllegalArgumentException(usage());
            Map<String, String> options = parse(args);
            return switch (args[0]) {
                case "enroll" -> enroll(options, input, out, err);
                case "install-credential" -> installCredential(options, input, out);
                default -> throw new IllegalArgumentException(usage());
            };
        } catch (ManagementApiException failure) {
            err.println("error: Console rejected enrollment (HTTP " + failure.statusCode()
                    + ", " + failure.errorCode() + "); obtain a valid one-time enrollment token");
            return 4;
        } catch (IllegalArgumentException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        } catch (IOException failure) {
            err.println("error: I/O failure; do not automatically retry enrollment. The Console may have consumed the one-time token.");
            return 3;
        }
    }

    private static int enroll(Map<String, String> options, InputStream input,
            java.io.PrintStream out, java.io.PrintStream err) throws IOException {
        URI endpoint = URI.create(required(options, "--endpoint"));
        if (!"https".equalsIgnoreCase(endpoint.getScheme())) {
            throw new IllegalArgumentException("--endpoint must use HTTPS");
        }
        Path credentialPath = Path.of(required(options, "--credential-file"));
        ManagementCredentialFile credentialFile = new ManagementCredentialFile(credentialPath);
        if (credentialFile.load().isPresent()) {
            throw new IllegalArgumentException("credential file already contains a registration; use Console credential rotation and install-credential");
        }
        String enrollmentToken = readSecret(input, "one-time enrollment token");
        var request = new EnrollRequest(enrollmentToken,
                required(options, "--instance-id"),
                required(options, "--runtime-version"),
                options.get("--deployment-id"),
                options.get("--hostname"),
                options.get("--platform"));
        var client = new ManagementClient(endpoint, Duration.ofSeconds(5), Duration.ofSeconds(15));
        final var registration = client.enroll(request);
        if (registration == null || registration.registrationToken() == null
                || registration.registrationToken().isBlank()) {
            err.println("error: Console returned an invalid enrollment response; credential was not written");
            return 4;
        }
        credentialFile.save(registration.registrationToken());
        out.println("Enrollment completed.");
        out.println("Registration ID: " + registration.registrationId());
        out.println("Registration expires at: " + registration.registrationExpiresAt());
        out.println("Lease expires at: " + registration.leaseExpiresAt());
        out.println("Heartbeat interval (seconds): " + registration.heartbeatIntervalSeconds());
        out.println("Registration credential stored at: " + credentialPath.toAbsolutePath().normalize());
        return 0;
    }

    private static int installCredential(Map<String, String> options, InputStream input,
            java.io.PrintStream out) throws IOException {
        Path credentialPath = Path.of(required(options, "--credential-file"));
        String registrationToken = readSecret(input, "new registration bearer token");
        new ManagementCredentialFile(credentialPath).save(registrationToken);
        out.println("Registration credential installed atomically at: "
                + credentialPath.toAbsolutePath().normalize());
        return 0;
    }

    private static String readSecret(InputStream input, String description) throws IOException {
        byte[] bytes = input.readNBytes(4098);
        if (bytes.length == 4098) {
            throw new IllegalArgumentException(description + " exceeds the maximum supported length");
        }
        String value = new String(bytes, StandardCharsets.UTF_8);
        if (value.endsWith("\n")) {
            value = value.substring(0, value.length() - 1);
            if (value.endsWith("\r")) value = value.substring(0, value.length() - 1);
        }
        if (value.isBlank()) throw new IllegalArgumentException(description + " must be provided on stdin");
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(description + " must be a single line");
        }
        return value;
    }

    private static Map<String, String> parse(String[] args) {
        Set<String> allowed = switch (args[0]) {
            case "enroll" -> Set.of("--endpoint", "--credential-file", "--instance-id", "--runtime-version",
                    "--deployment-id", "--hostname", "--platform");
            case "install-credential" -> Set.of("--credential-file");
            default -> throw new IllegalArgumentException(usage());
        };
        Map<String, String> values = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            String key = args[i];
            if (!allowed.contains(key)) throw new IllegalArgumentException("unknown option " + key);
            if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                throw new IllegalArgumentException("expected a value for " + key);
            }
            if (values.putIfAbsent(key, args[++i]) != null) {
                throw new IllegalArgumentException("duplicate option " + key);
            }
        }
        return values;
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("missing " + key);
        return value;
    }

    private static String usage() {
        return "usage: enroll --endpoint HTTPS_URL --credential-file PATH --instance-id ID --runtime-version VERSION "
                + "[--deployment-id ID] [--hostname HOST] [--platform PLATFORM] < enrollment-token, or "
                + "install-credential --credential-file PATH < registration-token";
    }
}
