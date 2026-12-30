package consumer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

import egovframework.EgovBootApplication;
import org.egovframe.rte.ptl.mvc.bind.exception.EgovRestExceptionHandler;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

// 기본 앱에는 등록하지 않고, 별도 컨텍스트에서만 실행환경의 오류 처리기를 사용합니다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        classes = {EgovBootApplication.class, RuntimeProblemContractTest.ConsumerAdvice.class},
        properties = {"server.address=127.0.0.1", "Globals.DbType=hsql"})
class RuntimeProblemContractTest {
    @RestControllerAdvice
    static class ConsumerAdvice extends EgovRestExceptionHandler {}

    @LocalServerPort int port;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private HttpRequest.Builder request() {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/auth/login-jwt?caller=private"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json");
    }

    @Test
    void malformedBody() throws Exception {
        var response = HTTP.send(request().POST(HttpRequest.BodyPublishers.ofString("{\"id\":")).build(),
                HttpResponse.BodyHandlers.ofString(UTF_8));
        problem(response, 400, """
                {"type":"about:blank","instance":"/auth/login-jwt","status":400,
                 "title":"Malformed Request","detail":"Request body could not be read."}
                """);
    }

    @Test
    void methodNotAllowed() throws Exception {
        var response = HTTP.send(request().GET().build(), HttpResponse.BodyHandlers.ofString(UTF_8));
        assertEquals(List.of("POST"), response.headers().allValues("Allow"));
        problem(response, 405, """
                {"type":"about:blank","instance":"/auth/login-jwt","status":405,
                 "title":"Method Not Allowed","detail":"The request method is not supported for this resource."}
                """);
    }

    private static void problem(HttpResponse<String> response, int status, String snapshot) throws Exception {
        assertEquals(status, response.statusCode());
        assertTrue(MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(
                MediaType.parseMediaType(response.headers().firstValue("Content-Type").orElseThrow())));
        JSONObject body = new JSONObject(response.body());
        OffsetDateTime.parse(assertInstanceOf(String.class, body.remove("timestamp")));
        JSONAssert.assertEquals(snapshot, body, JSONCompareMode.STRICT);
    }
}
