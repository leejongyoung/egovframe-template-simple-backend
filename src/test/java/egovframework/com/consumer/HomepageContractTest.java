package egovframework.com.consumer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;

import egovframework.com.cmm.LoginVO;
import egovframework.com.jwt.EgovJwtTokenUtil;
import egovframework.let.cop.bbs.domain.model.Board;
import egovframework.let.cop.bbs.service.EgovBBSManageService;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "Globals.DbType=hsql"})
class HomepageContractTest {
    static final String BOARD = "BBSMSTR_AAAAAAAAAAAA";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort int port;
    @Autowired EgovJwtTokenUtil tokens;
    @Autowired RequestMappingHandlerAdapter mvc;
    @Autowired EgovBBSManageService boards;

    static Board insert(EgovBBSManageService service, String bbsId, String title) throws Exception {
        var board = new Board();
        board.setBbsId(bbsId);
        board.setNttSj(title);
        board.setNttCn(title + " 내용");
        service.insertBoardArticle(board);
        return board;
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(45)).header("Accept", "application/json");
    }

    private String json(HttpRequest.Builder request, int status) throws Exception {
        var response = HTTP.send(request.GET().build(), HttpResponse.BodyHandlers.ofString(UTF_8));
        assertEquals(status, response.statusCode());
        assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(
                MediaType.parseMediaType(response.headers().firstValue("Content-Type").orElseThrow())));
        return response.body();
    }

    @Test
    void publishedDocument() throws Exception {
        var admin = new LoginVO();
        admin.setId("admin");
        admin.setName("admin");
        admin.setUserSe("USR");
        admin.setUniqId("TEST_admin");
        admin.setGroupNm("ROLE_ADMIN");
        String document = json(request("/v3/api-docs").header("Cookie", "ACCESS_TOKEN=" + tokens.generateToken(admin)), 200);
        var spec = new JSONObject(document);
        assertEquals("Simple Homepage Project API", spec.getJSONObject("info").getString("title"));
        var scheme = spec.getJSONObject("components").getJSONObject("securitySchemes").getJSONObject("Authorization");
        assertEquals("apiKey", scheme.getString("type"));
        assertEquals("header", scheme.getString("in"));
        assertEquals("Authorization", scheme.getString("name"));
        assertEquals("getMgtMainPage", spec.getJSONObject("paths").getJSONObject("/mainPage").getJSONObject("get").getString("operationId"));
        Path dir = Files.createDirectories(Path.of("target", "consumer"));
        Files.writeString(dir.resolve("api.json"), document, UTF_8);
    }

    @Test
    void homepageListsAndBoardRowsAgree() throws Exception {
        Board notice = insert(boards, BOARD, "민원실 \"방문\" 안내");
        Board gallery = insert(boards, "BBSMSTR_BBBBBBBBBBBB", "한글 갤러리");
        var home = new JSONObject(json(request("/mainPage"), 200));
        assertEquals(200, home.get("resultCode"));
        assertEquals("성공했습니다.", home.getString("resultMessage"));
        var lists = home.getJSONObject("result");
        assertEquals(2, lists.length());
        var notices = lists.getJSONArray("notiList");
        assertTrue(notices.length() > 0 && notices.length() <= 5);
        assertEquals(notice.getNttId(), notices.getJSONObject(0).getLong("nttId"));
        assertEquals("민원실 &quot;방문&quot; 안내", notices.getJSONObject(0).getString("nttSj"));
        var images = lists.getJSONArray("galList");
        assertTrue(images.length() > 0 && images.length() <= 5);
        assertEquals(gallery.getNttSj(), images.getJSONObject(0).getString("nttSj"));
        var page = new JSONObject(json(request("/board?bbsId=" + BOARD + "&pageIndex=1"), 200));
        assertEquals(200, page.get("resultCode"));
        var result = page.getJSONObject("result");
        assertSame(JSONObject.NULL, result.get("user"));
        var rows = result.getJSONArray("resultList");
        assertTrue(result.getInt("resultCnt") >= rows.length());
        assertEquals(1, result.getJSONObject("paginationInfo").getInt("currentPageNo"));
        for (int i = 0; i < notices.length(); i++) {
            var row = notices.getJSONObject(i);
            assertEquals(BOARD, row.getString("bbsId"));
            assertInstanceOf(Number.class, row.get("nttId"));
            assertFalse(row.getString("nttSj").isBlank());
            LocalDate.parse(row.getString("frstRegisterPnttm"));
            JSONAssert.assertEquals(row, rows.getJSONObject(i), JSONCompareMode.STRICT);
        }
    }

    @Test
    void nullResultsStayAbsentOnInvalidAndMissingArticles() throws Exception {
        for (String index : new String[]{"0", "not-a-number", "2147483647"}) {
            JSONAssert.assertEquals("""
                    {"resultCode":900,"resultMessage":"입력값 무결성 오류 입니다."}
                    """, json(request("/board?bbsId=" + BOARD + "&pageIndex=" + index), 200), JSONCompareMode.STRICT);
        }
        JSONAssert.assertEquals("""
                {"resultCode":404,"resultMessage":"요청한 정보를 찾을 수 없습니다."}
                """, json(request("/board/" + BOARD + "/999999999"), 200), JSONCompareMode.STRICT);
    }

    @Test
    void anonymousApiKeepsItsOwnErrorEnvelope() throws Exception {
        JSONAssert.assertEquals("""
                {"resultCode":403,"resultMessage":"인가된 사용자가 아닙니다.","result":{}}
                """, json(request("/mypage"), 401), JSONCompareMode.STRICT);
    }

    @Test
    void mvcSelectsTheExpectedJsonConverter() {
        String boot = SpringBootVersion.getVersion();
        String converter = switch (boot) {
            case "3.5.16" -> "MappingJackson2HttpMessageConverter";
            case "4.1.4", "4.2.1" -> "JacksonJsonHttpMessageConverter";
            default -> throw new AssertionError(boot);
        };
        assertEquals(converter, mvc.getMessageConverters().stream()
                .filter(c -> c.canWrite(egovframework.com.cmm.service.ResultVO.class, MediaType.APPLICATION_JSON))
                .findFirst().orElseThrow().getClass().getSimpleName());
    }
}
