package com.example.backend.merchant;

import com.example.backend.auth.service.LoginService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MerchantHttpTests {
    @LocalServerPort int port;
    @Autowired JdbcClient db;
    @Autowired LoginService login;
    @Autowired ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();
    private final String run = UUID.randomUUID().toString();
    private final String company = "Market " + run;

    @AfterEach
    void cleanUp() {
        db.sql("delete from merchant_review where merchant_id in (select id from merchant where name = ?)")
                .param(company).update();
        db.sql("delete from merchant_membership where merchant_id in (select id from merchant where name = ?)")
                .param(company).update();
        db.sql("delete from merchant where name = ?").param(company).update();
        db.sql("delete from app_user where username in (?, ?)").param("a" + run).param("b" + run).update();
    }

    @Test
    void registersOnePendingCompanyEvenForConcurrentRequests() throws Exception {
        String owner = account("a");
        var request = builder("", owner).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of(
                        "name", " " + company + " ", "role", "ADMIN", "status", "APPROVED")))).build();
        var first = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var second = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var a = first.join();
        var b = second.join();
        assertThat(java.util.List.of(a.statusCode(), b.statusCode())).containsExactlyInAnyOrder(201, 409);
        var result = json.readTree((a.statusCode() == 201 ? a : b).body());
        assertThat(result.get("name").asString()).isEqualTo(company);
        assertThat(result.get("role").asString()).isEqualTo("OWNER");
        assertThat(result.get("status").asString()).isEqualTo("PENDING");
        assertThat(db.sql("select count(*) from merchant where name = ?").param(company).query(Integer.class).single()).isOne();
        assertThat(json.readTree(get(owner).body())).isEqualTo(result);
        String member = account("b");
        assertThat(get(member).statusCode()).isEqualTo(404);
        db.sql("""
                insert into merchant_membership(user_id, merchant_id, role)
                select id, ?, 'MANAGER' from app_user where username = ?
                """).param(UUID.fromString(result.get("id").asString())).param("b" + run).update();
        var shared = json.readTree(get(member).body());
        assertThat(shared.get("id")).isEqualTo(result.get("id"));
        assertThat(shared.get("role").asString()).isEqualTo("MANAGER");
    }

    @Test
    void requiresAuthenticationAndRejectsAnEmptyCompanyName() throws Exception {
        assertThat(get(null).statusCode()).isEqualTo(401);
        var request = builder("", account("a")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"   \"}")).build();
        assertThat(http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(400);
    }

    private String account(String prefix) {
        String name = prefix + run;
        UUID id = db.sql("""
                insert into app_user(username, email, password_hash) values (?, ?, '$argon2id$testfixture')
                returning payflow_id
                """).param(name).param(name + "@example.test").query(UUID.class).single();
        return login.accessToken(id, 0);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"approve,APPROVED", "reject,REJECTED"})
    void onlyGlobalAdminsCanReviewPendingMerchants(String action, String status) throws Exception {
        String owner = account("a");
        String admin = account("b");
        UUID merchant = apply(owner);
        assertThat(db.sql("select count(*) from wallet where merchant_id = ?")
                .param(merchant).query(Integer.class).single()).isZero();
        String target = "/" + merchant + "/" + action;
        assertThat(adminCall("/pending", null, false).statusCode()).isEqualTo(401);
        assertThat(adminCall("/pending", owner, false).statusCode()).isEqualTo(403);
        assertThat(adminCall(target, owner, true).statusCode()).isEqualTo(403);
        db.sql("update app_user set role = 'ADMIN' where username = ?").param("b" + run).update();
        var pending = adminCall("/pending", admin, false);
        assertThat(pending.statusCode()).isEqualTo(200);
        assertThat(pending.body()).contains(merchant.toString());
        var decided = adminCall(target, admin, true);
        assertThat(decided.statusCode()).isEqualTo(200);
        assertThat(json.readTree(decided.body()).get("status").asString()).isEqualTo(status);
        assertThat(json.readTree(get(owner).body()).get("status").asString()).isEqualTo(status);
        assertThat(adminCall("/pending", admin, false).body()).doesNotContain(merchant.toString());
        assertThat(adminCall(target, admin, true).statusCode()).isEqualTo(409);
        var balances = db.sql("select balance from wallet where merchant_id = ? and currency = 'EUR'")
                .param(merchant).query(java.math.BigDecimal.class).list();
        if (status.equals("APPROVED")) {
            assertThat(balances).containsExactly(new java.math.BigDecimal("0.00"));
        } else {
            assertThat(balances).isEmpty();
        }
        assertThat(adminCall("/" + UUID.randomUUID() + "/" + action, admin, true).statusCode()).isEqualTo(404);
        assertThat(db.sql("""
                select decision from merchant_review r join app_user u on r.reviewer_id = u.id
                where merchant_id = ? and u.username = ? and reviewed_at is not null
                """).param(merchant).param("b" + run).query(String.class).single()).isEqualTo(status);
        db.sql("update app_user set role = 'USER' where username = ?").param("b" + run).update();
        assertThat(adminCall("/pending", admin, false).statusCode()).isEqualTo(403);
    }

    @Test
    void concurrentDecisionsRecordExactlyOneOutcome() throws Exception {
        UUID merchant = apply(account("a"));
        String admin = account("b");
        db.sql("update app_user set role = 'ADMIN' where username = ?").param("b" + run).update();
        var approve = http.sendAsync(adminRequest("/" + merchant + "/approve", admin, true), HttpResponse.BodyHandlers.ofString());
        var reject = http.sendAsync(adminRequest("/" + merchant + "/reject", admin, true), HttpResponse.BodyHandlers.ofString());
        assertThat(java.util.List.of(approve.join().statusCode(), reject.join().statusCode())).containsExactlyInAnyOrder(200, 409);
        assertThat(db.sql("""
                select count(*) from merchant m join merchant_review r on r.merchant_id = m.id
                where m.id = ? and m.status = r.decision
                """).param(merchant).query(Integer.class).single()).isOne();
    }

    private UUID apply(String owner) throws Exception {
        var request = builder("", owner).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("name", company)))).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        return UUID.fromString(json.readTree(response.body()).get("id").asString());
    }

    private HttpRequest adminRequest(String path, String token, boolean post) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/admin/merchants" + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return (post ? builder.POST(HttpRequest.BodyPublishers.noBody()) : builder.GET()).build();
    }

    private HttpResponse<String> adminCall(String path, String token, boolean post) throws Exception {
        return http.send(adminRequest(path, token, post), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder builder(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/merchants" + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return request;
    }

    private HttpResponse<String> get(String token) throws Exception {
        return http.send(builder("/me", token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
