package egovframework.com.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import egovframework.com.cmm.LoginVO;
import egovframework.com.jwt.EgovJwtTokenUtil;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/** 보안 필터가 직접 쓰는 오류 JSON을 기준판과 Boot 4에서 같은 값으로 검증합니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityErrorContractTest {

    private final HttpClient client = HttpClient.newHttpClient();
    @Value("${local.server.port}")
    private int port;
    @Autowired
    private EgovJwtTokenUtil tokens;

    @Test
    void anonymousRequestReceivesTheCommonAuthenticationError() throws Exception {
        JSONObject body = json(get("/members", null), 401);

        assertThat(body.getInt("resultCode")).isEqualTo(403);
        assertThat(body.getString("resultMessage")).isEqualTo("인가된 사용자가 아닙니다.");
        assertThat(body.getJSONObject("result").length()).isZero();
        assertThat(body.length()).isEqualTo(3);
    }

    @Test
    void invalidTokenIsRejectedEvenOnPublicPages() throws Exception {
        JSONObject body = json(get("/mainPage", "Bearer invalid.jwt.token"), 401);

        assertThat(body.getString("resultCode")).isEqualTo("401");
        assertThat(body.getString("resultMessage")).isEqualTo("invalid or expired token");
    }

    @Test
    void memberIsForbiddenFromAdministration() throws Exception {
        LoginVO member = new LoginVO();
        member.setId("USER");
        member.setName("사용자");
        member.setUserSe("USR");
        member.setUniqId("USRCNFRM_CONTRACT");
        member.setOrgnztId("ORGNZT_0000000000000");
        member.setEmail("user@example.com");
        member.setGroupNm("ROLE_USER");

        JSONObject body = json(get("/members", "Bearer " + tokens.generateToken(member)), 403);

        assertThat(body.getInt("status")).isEqualTo(403);
        assertThat(body.getString("error")).isEqualTo("Forbidden");
        assertThat(body.getString("path")).isEqualTo("/members");
        assertThat(body.has("trace")).isFalse();
    }

    private HttpResponse<String> get(String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "application/json");
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JSONObject json(HttpResponse<String> response, int status) throws Exception {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/json"));
        return new JSONObject(response.body());
    }
}
