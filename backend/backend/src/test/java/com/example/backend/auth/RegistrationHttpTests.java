package com.example.backend.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@org.springframework.test.context.TestPropertySource(properties = "payflow.mail-directory=target/test-mail")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegistrationHttpTests {
    @LocalServerPort int port;
    @Autowired JdbcClient db;
    @Autowired ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();
    private final String password = "ein langes Testpasswort";
    private final java.util.Set<String> loginNames = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @AfterEach
    void removeLoginEventsForTestIdentities() {
        for (String name : loginNames) {
            db.sql("delete from login_event where username_key = sha256(convert_to(lower(cast(? as text)), 'UTF8'))")
                    .param(name.strip()).update();
        }
    }

    @Test
    void registersAndRejectsDuplicateIdentities() throws Exception {
        String name = "Test-" + UUID.randomUUID();
        String email = name + "@example.test";
        try {
            var response = post(json.writeValueAsString(Map.of("username", name, "email", email,
                    "password", password, "role", "ADMIN")));
            assertThat(response.statusCode()).isEqualTo(201);
            var body = json.readTree(response.body());
            assertThat(body.size()).isOne();
            UUID id = UUID.fromString(body.get("payflowId").asString());
            var row = db.sql("select role, password_hash from app_user where payflow_id = ?")
                    .param(id).query().singleRow();
            assertThat(row.get("role")).isEqualTo("USER");
            var wallet = db.sql("select currency, balance from wallet join app_user on wallet.user_id = app_user.id where payflow_id = ?")
                    .param(id).query().singleRow();
            assertThat(wallet.get("currency")).isEqualTo("EUR");
            assertThat((java.math.BigDecimal) wallet.get("balance")).isEqualByComparingTo("0.00");
            String hash = (String) row.get("password_hash");
            assertThat(hash).startsWith("$argon2id$");
            assertThat(Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().matches(password, hash)).isTrue();
            assertConflict(name.toUpperCase(java.util.Locale.ROOT), "other-" + email);
            assertConflict("other-" + name, email.toLowerCase(java.util.Locale.ROOT));
        } finally {
            db.sql("delete from app_user where username in (?, ?)").param(name).param("other-" + name).update();
        }
    }

    @Test
    void rejectsMalformedJsonAndInvalidFields() throws Exception {
        for (String invalid : new String[]{"{", "{}", """
                {"username":"ValidName","email":"a@example.test","password":"short"}
                """, """
                {"username":"ValidName","email":"invalid","password":"ein langes Testpasswort"}
                """, """
                {"username":"!","email":"a@example.test","password":"ein langes Testpasswort"}
                """}) {
            var response = post(invalid);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json.readTree(response.body()).get("code").asString()).isEqualTo("INVALID_REGISTRATION");
        }
    }

    private void assertConflict(String name, String email) throws Exception {
        var response = post(json.writeValueAsString(Map.of("username", name, "email", email, "password", password)));
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(json.readTree(response.body()).get("code").asString()).isEqualTo("IDENTITY_ALREADY_USED");
    }

    @Test
    void logsInRegisteredUsersAndEnforcesAccountBlocks() throws Exception {
        String name = "Login-" + UUID.randomUUID();
        try {
            var registered = post(json.writeValueAsString(Map.of("username", name,
                    "email", name + "@example.test", "password", password)));
            assertThat(registered.statusCode()).isEqualTo(201);
            var success = login(name.toUpperCase(java.util.Locale.ROOT), password);
            assertThat(success.statusCode()).isEqualTo(200);
            var body = json.readTree(success.body());
            assertThat(body.get("expiresIn").asLong()).isEqualTo(600);
            assertThat(body.get("tokenType").asString()).isEqualTo("Bearer");
            String token = body.get("accessToken").asString();
            assertThat(protectedRequest(token)).isEqualTo(200);
            assertThat(protectedRequest("invalid")).isEqualTo(401);
            var wrong = login(name, "incorrect password");
            assertThat(wrong.statusCode()).isEqualTo(401);
            var unknown = login("Missing-" + UUID.randomUUID(), password);
            assertThat(unknown.statusCode()).isEqualTo(401);
            assertThat(unknown.body()).isEqualTo(wrong.body());
            db.sql("update app_user set blocked_at = current_timestamp where username = ?").param(name).update();
            var blocked = login(name, password);
            assertThat(blocked.statusCode()).isEqualTo(401);
            assertThat(blocked.body()).isEqualTo(wrong.body());
            assertThat(protectedRequest(token)).isEqualTo(401);
            assertThat(login("", "").statusCode()).isEqualTo(400);
        } finally {
            db.sql("delete from app_user where username = ?").param(name).update();
        }
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        loginNames.add(username);
        return authPost("login", json.writeValueAsString(Map.of("username", username, "password", password)), "", csrf());
    }

    @Test
    void serializesParallelLoginAttemptsAndReopensThePairAfterCooldown() throws Exception {
        String name = "Limit-" + UUID.randomUUID();
        String neighbor = "Neighbor-" + UUID.randomUUID();
        try {
            for (String user : java.util.List.of(name, neighbor)) {
                assertThat(post(json.writeValueAsString(Map.of("username", user,
                        "email", user + "@example.test", "password", password))).statusCode()).isEqualTo(201);
            }
            try (var pool = java.util.concurrent.Executors.newFixedThreadPool(7)) {
                var requests = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < 7; i++) {
                    String spelling = i % 2 == 0 ? name : name.toUpperCase(java.util.Locale.ROOT);
                    requests.add(pool.submit(() -> login(spelling, "wrong").statusCode()));
                }
                var statuses = new java.util.ArrayList<Integer>();
                for (var request : requests) statuses.add(request.get(30, java.util.concurrent.TimeUnit.SECONDS));
                assertThat(statuses).containsExactlyInAnyOrder(401, 401, 401, 401, 401, 429, 429);
            }
            var limited = login(name, password);
            assertThat(limited.statusCode()).isEqualTo(429);
            assertThat(Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 900);
            assertThat(json.readTree(limited.body()).get("code").asString()).isEqualTo("LOGIN_THROTTLED");
            assertThat(login(neighbor, password).statusCode()).isEqualTo(200);
            String byName = " where username_key = sha256(convert_to(lower(cast(? as text)), 'UTF8'))";
            assertThat(db.sql("select outcome from login_event" + byName).param(name).query(String.class).list())
                    .containsExactlyInAnyOrder("FAILURE", "FAILURE", "FAILURE", "FAILURE", "FAILURE",
                            "THROTTLED", "THROTTLED", "THROTTLED");
            db.sql("update login_event set occurred_at = occurred_at - interval '16 minutes'" + byName)
                    .param(name).update();
            assertThat(login(name, password).statusCode()).isEqualTo(200);
            assertThat(db.sql("select count(*) from login_event" + byName + " and outcome = 'SUCCESS'")
                    .param(name).query(Integer.class).single()).isOne();
        } finally {
            db.sql("delete from app_user where username in (?, ?)").param(name).param(neighbor).update();
        }
    }

    @Test
    void limitsAnAddressAcrossDistinctUnknownUsernames() throws Exception {
        String prefix = "Absent-" + UUID.randomUUID();
        for (int i = 0; i < 30; i++) {
            assertThat(login(prefix + i, "wrong").statusCode()).isEqualTo(401);
        }
        var limited = login(prefix + "next", "wrong");
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 900);
    }

    private record Csrf(String cookie, String header, String value) {}

    private Csrf csrf() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/csrf")).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var body = json.readTree(response.body());
        return new Csrf(cookiePair(response, "XSRF-TOKEN"), body.get("headerName").asString(), body.get("token").asString());
    }

    private String cookiePair(HttpResponse<String> response, String name) {
        return response.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith(name + "="))
                .findFirst().orElseThrow().split(";", 2)[0];
    }

    private HttpResponse<String> authPost(String path, String body, String refreshCookie, Csrf csrf) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/" + path))
                .header("Content-Type", "application/json");
        String cookies = refreshCookie;
        if (csrf != null) {
            builder.header(csrf.header(), csrf.value());
            cookies = refreshCookie.isEmpty() ? csrf.cookie() : csrf.cookie() + "; " + refreshCookie;
        }
        if (!cookies.isEmpty()) builder.header("Cookie", cookies);
        return http.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rotatesCookiesRejectsReplayAndRevokesOnlyTheLoggedOutSession() throws Exception {
        String name = "Refresh-" + UUID.randomUUID();
        try {
            assertThat(post(json.writeValueAsString(Map.of("username", name, "email", name + "@example.test",
                    "password", password))).statusCode()).isEqualTo(201);
            var csrf = csrf();
            var signedIn = login(name, password);
            var original = cookiePair(signedIn, "payflow_refresh");
            assertThat(signedIn.headers().allValues("Set-Cookie")).anySatisfy(c ->
                    assertThat(c).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth"));
            assertThat(json.readTree(signedIn.body()).size()).isEqualTo(3);
            assertThat(authPost("refresh", "", original, null).statusCode()).isEqualTo(403);
            assertThat(authPost("logout", "", original, null).statusCode()).isEqualTo(403);
            var independent = cookiePair(login(name, password), "payflow_refresh");
            var refreshed = authPost("refresh", "", original, csrf);
            assertThat(refreshed.statusCode()).isEqualTo(200);
            var successor = cookiePair(refreshed, "payflow_refresh");
            assertThat(successor).isNotEqualTo(original);
            assertThat(protectedRequest(json.readTree(refreshed.body()).get("accessToken").asString())).isEqualTo(200);
            assertThat(authPost("refresh", "", original, csrf).statusCode()).isEqualTo(401);
            assertThat(authPost("refresh", "", successor, csrf).statusCode()).isEqualTo(401);
            var active = authPost("refresh", "", independent, csrf);
            assertThat(active.statusCode()).isEqualTo(200);
            var latest = cookiePair(active, "payflow_refresh");
            var logout = authPost("logout", "", latest, csrf);
            assertThat(logout.statusCode()).isEqualTo(204);
            assertThat(logout.headers().firstValue("Set-Cookie").orElseThrow()).contains("Max-Age=0");
            assertThat(authPost("refresh", "", latest, csrf).statusCode()).isEqualTo(401);
            assertThat(authPost("refresh", "", "", csrf).statusCode()).isEqualTo(401);
        } finally {
            db.sql("delete from app_user where username = ?").param(name).update();
        }
    }

    private int protectedRequest(String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/hello"))
                .header("Authorization", "Bearer " + token).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void returnsOnlyTheSignedInUsersCurrentProfile() throws Exception {
        String first = "First-" + UUID.randomUUID();
        String second = "Second-" + UUID.randomUUID();
        try {
            for (String name : new String[]{first, second}) {
                var registered = post(json.writeValueAsString(Map.of("username", name,
                        "email", name + "@example.test", "password", password)));
                assertThat(registered.statusCode()).isEqualTo(201);
                var id = json.readTree(registered.body()).get("payflowId").asString();
                var signedIn = login(name, password);
                assertThat(signedIn.statusCode()).isEqualTo(200);
                var token = json.readTree(signedIn.body()).get("accessToken").asString();
                boolean verified = name.equals(second);
                if (verified) {
                    db.sql("update app_user set email_verified_at = current_timestamp where username = ?")
                            .param(name).update();
                }
                var response = profile(token);
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
                var expected = Map.of("username", name, "payflowId", id, "email", name + "@example.test",
                        "role", "USER", "emailVerified", verified);
                assertThat(json.readTree(response.body())).isEqualTo(json.valueToTree(expected));
                if (verified) {
                    db.sql("update app_user set blocked_at = current_timestamp where username = ?").param(name).update();
                    assertThat(profile(token).statusCode()).isEqualTo(401);
                }
            }
        } finally {
            db.sql("delete from app_user where username in (?, ?)").param(first).param(second).update();
        }
    }

    @Test
    void requiresAValidBearerTokenForTheProfile() throws Exception {
        assertThat(profile(null).statusCode()).isEqualTo(401);
        assertThat(profile("invalid").statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> profile(String token) throws Exception {
        return authenticatedGet("/api/v1/users/me", token);
    }

    @Test
    void newCustomerHasPrivateEmptyHistoriesAndAnUnverifiedBankAccount() throws Exception {
        String name = "Fresh-" + UUID.randomUUID();
        try {
            assertThat(post(json.writeValueAsString(Map.of("username", name, "email",
                    name + "@example.test", "password", password))).statusCode()).isEqualTo(201);
            String token = json.readTree(login(name, password).body()).get("accessToken").asString();
            for (String path : java.util.List.of("/api/v1/payments/p2p", "/api/v1/payments/merchant/history",
                    "/api/v1/merchant-payment-requests/me", "/api/v1/wallet/activity", "/api/v1/wallet/bank-account")) {
                assertThat(authenticatedGet(path, null).statusCode()).as(path).isEqualTo(401);
                var response = authenticatedGet(path, token);
                assertThat(response.statusCode()).as(path).isEqualTo(200);
                assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
                var body = json.readTree(response.body());
                if (path.endsWith("bank-account")) {
                    assertThat(body.get("verified").asBoolean()).isFalse();
                    assertThat(body.get("transactions").size()).isZero();
                } else if (path.endsWith("activity")) {
                    assertThat(body.get("entries").size()).isZero();
                    assertThat(body.get("hasMore").asBoolean()).isFalse();
                } else {
                    assertThat(body.isArray()).isTrue();
                    assertThat(body.size()).isZero();
                }
            }
        } finally {
            db.sql("delete from app_user where username = ?").param(name).update();
        }
    }

    @Test
    void readsOnlyTheCallersWalletBalance() throws Exception {
        String first = "Wallet-" + UUID.randomUUID();
        String second = "Wallet-" + UUID.randomUUID();
        try {
            for (String name : java.util.List.of(first, second)) {
                assertThat(post(json.writeValueAsString(Map.of("username", name, "email",
                        name + "@example.test", "password", password))).statusCode()).isEqualTo(201);
            }
            db.sql("update wallet set balance = 12.34 where user_id = (select id from app_user where username = ?)")
                    .param(first).update();
            for (String name : java.util.List.of(first, second)) {
                var response = login(name, password);
                assertThat(response.statusCode()).isEqualTo(200);
                String token = json.readTree(response.body()).get("accessToken").asString();
                var wallet = authenticatedGet("/api/v1/wallet", token);
                assertThat(wallet.statusCode()).isEqualTo(200);
                assertThat(wallet.headers().firstValue("Cache-Control")).contains("no-store");
                assertThat(json.readTree(wallet.body())).isEqualTo(json.valueToTree(
                        Map.of("currency", "EUR", "balance", name.equals(first) ? "12.34" : "0.00")));
            }
            assertThat(authenticatedGet("/api/v1/wallet", null).statusCode()).isEqualTo(401);
        } finally {
            db.sql("delete from app_user where username in (?, ?)").param(first).param(second).update();
        }
    }

    private HttpResponse<String> authenticatedGet(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return http.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void verifiesEmailOnceWithTheLatestUnexpiredAccountCode() throws Exception {
        String owner = "Mail-" + UUID.randomUUID();
        String other = "Other-" + UUID.randomUUID();
        try {
            for (String name : java.util.List.of(owner, other)) {
                assertThat(post(json.writeValueAsString(Map.of("username", name, "email", name + "@example.test",
                        "password", password))).statusCode()).isEqualTo(201);
            }
            String bearer = json.readTree(login(owner, password).body()).get("accessToken").asString();
            String otherBearer = json.readTree(login(other, password).body()).get("accessToken").asString();
            assertThat(json.readTree(profile(bearer).body()).get("emailVerified").asBoolean()).isFalse();
            var first = verificationRequest(bearer, "request", "{}");
            assertThat(first.statusCode()).isEqualTo(200);
            assertThat(first.headers().firstValue("Cache-Control")).contains("no-store");
            var mail = json.readTree(first.body());
            assertThat(mail.get("recipient").asString()).isEqualTo(owner + "@example.test");
            String oldCode = mail.get("code").asString();
            String latest = json.readTree(verificationRequest(bearer, "request", "{}").body()).get("code").asString();
            assertThat(confirmCode(bearer, oldCode)).isEqualTo(400);
            assertThat(confirmCode(otherBearer, latest)).isEqualTo(400);
            db.sql("update app_user set email_verification_expires_at = current_timestamp where username = ?")
                    .param(owner).update();
            assertThat(confirmCode(bearer, latest)).isEqualTo(400);
            assertThat(json.readTree(profile(bearer).body()).get("emailVerified").asBoolean()).isFalse();
            var fresh = json.readTree(verificationRequest(bearer, "request", "{}").body()).get("code").asString();
            assertThat(confirmCode(bearer, fresh)).isEqualTo(204);
            assertThat(confirmCode(bearer, fresh)).isEqualTo(400);
            assertThat(verificationRequest(bearer, "request", "{}").statusCode()).isEqualTo(409);
            assertThat(json.readTree(profile(bearer).body()).get("emailVerified").asBoolean()).isTrue();
            assertThat(json.readTree(profile(otherBearer).body()).get("emailVerified").asBoolean()).isFalse();
        } finally {
            db.sql("delete from app_user where username in (?, ?)").param(owner).param(other).update();
        }
    }

    private int confirmCode(String bearer, String code) throws Exception {
        return verificationRequest(bearer, "confirm", json.writeValueAsString(Map.of("code", code))).statusCode();
    }

    @Test
    void resetsVerifiedAccountUsingOnlyItsLocalMailboxCode() throws Exception {
        String name = "Reset-" + UUID.randomUUID();
        String email = name + "@example.test";
        String replacement = "Replacement from local mail";
        var recipient = post(json.writeValueAsString(Map.of("username", name, "email", email, "password", password)));
        assertThat(recipient.statusCode()).isEqualTo(201);
        var file = java.nio.file.Path.of("target/test-mail", json.readTree(recipient.body()).get("payflowId").asString() + ".txt");
        try {
            var proof = csrf();
            String address = json.writeValueAsString(Map.of("email", email));
            var unknown = authPost("password-reset/request", "{\"email\":\"missing@example.test\"}", "", proof);
            assertThat(unknown.statusCode()).isEqualTo(202);
            assertThat(unknown.body()).isEmpty();
            assertThat(authPost("password-reset/request", address, "", proof).statusCode()).isEqualTo(202);
            assertThat(file).doesNotExist();
            var signedIn = login(name, password);
            String bearer = json.readTree(signedIn.body()).get("accessToken").asString();
            var mail = json.readTree(verificationRequest(bearer, "request", "{}").body());
            assertThat(confirmCode(bearer, mail.get("code").asString())).isEqualTo(204);
            assertThat(authPost("password-reset/request", address, "", null).statusCode()).isEqualTo(403);
            var accepted = authPost("password-reset/request", address, "", proof);
            assertThat(accepted.statusCode()).isEqualTo(202);
            assertThat(accepted.body()).isEqualTo(unknown.body());
            String first = java.nio.file.Files.readString(file);
            assertThat(authPost("password-reset/request", address, "", proof).statusCode()).isEqualTo(202);
            assertThat(resetPassword(first, replacement, proof)).isEqualTo(400);
            String second = java.nio.file.Files.readString(file);
            db.sql("update app_user set password_reset_expires_at = current_timestamp where username = ?").param(name).update();
            assertThat(resetPassword(second, replacement, proof)).isEqualTo(400);
            assertThat(authPost("password-reset/request", address, "", proof).statusCode()).isEqualTo(202);
            String valid = java.nio.file.Files.readString(file);
            assertThat(resetPassword(valid, "short", proof)).isEqualTo(400);
            assertThat(resetPassword(valid, replacement, proof)).isEqualTo(204);
            assertThat(resetPassword(valid, replacement, proof)).isEqualTo(400);
            assertThat(profile(bearer).statusCode()).isEqualTo(401);
            assertThat(authPost("refresh", "", cookiePair(signedIn, "payflow_refresh"), proof).statusCode()).isEqualTo(401);
            assertThat(login(name, password).statusCode()).isEqualTo(401);
            assertThat(login(name, replacement).statusCode()).isEqualTo(200);
        } finally {
            db.sql("delete from app_user where username = ?").param(name).update();
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    private int resetPassword(String code, String replacement, Csrf csrf) throws Exception {
        return authPost("password-reset/confirm", json.writeValueAsString(Map.of("code", code,
                "newPassword", replacement)), "", csrf).statusCode();
    }

    private HttpResponse<String> verificationRequest(String bearer, String action, String body) throws Exception {
        var uri = URI.create("http://localhost:" + port + "/api/v1/auth/email-verification/" + action);
        var request = HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + bearer)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void changesPasswordAndRevokesExistingSessions() throws Exception {
        String name = "Change-" + UUID.randomUUID();
        String replacement = "A different password for this test";
        try {
            assertThat(post(json.writeValueAsString(Map.of("username", name,
                    "email", name + "@example.test", "password", password))).statusCode()).isEqualTo(201);
            var first = login(name, password);
            var second = login(name, password);
            String bearer = json.readTree(first.body()).get("accessToken").asString();
            var csrf = csrf();
            assertThat(changePassword(null, csrf, password, replacement).statusCode()).isEqualTo(401);
            assertThat(changePassword(bearer, csrf, "incorrect", replacement).statusCode()).isEqualTo(401);
            assertThat(changePassword(bearer, csrf, password, password).statusCode()).isEqualTo(400);
            assertThat(changePassword(bearer, csrf, password, "short").statusCode()).isEqualTo(400);
            assertThat(profile(bearer).statusCode()).isEqualTo(200);
            var result = changePassword(bearer, csrf, password, replacement);
            assertThat(result.statusCode()).isEqualTo(204);
            assertThat(result.headers().firstValue("Set-Cookie").orElseThrow()).contains("Max-Age=0");
            for (var session : java.util.List.of(first, second)) {
                assertThat(profile(json.readTree(session.body()).get("accessToken").asString()).statusCode()).isEqualTo(401);
                assertThat(authPost("refresh", "", cookiePair(session, "payflow_refresh"), csrf).statusCode()).isEqualTo(401);
            }
            assertThat(login(name, password).statusCode()).isEqualTo(401);
            var fresh = login(name, replacement);
            assertThat(fresh.statusCode()).isEqualTo(200);
            assertThat(profile(json.readTree(fresh.body()).get("accessToken").asString()).statusCode()).isEqualTo(200);
        } finally {
            db.sql("delete from app_user where username = ?").param(name).update();
        }
    }

    private HttpResponse<String> changePassword(String token, Csrf csrf, String current, String replacement) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/password"))
                .header("Content-Type", "application/json").header("Cookie", csrf.cookie()).header(csrf.header(), csrf.value());
        if (token != null) request.header("Authorization", "Bearer " + token);
        String body = json.writeValueAsString(Map.of("currentPassword", current, "newPassword", replacement));
        return http.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String body) throws Exception {
        return post("/api/v1/auth/register", body);
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
