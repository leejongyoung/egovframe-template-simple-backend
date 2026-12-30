package egovframework.com.consumer;

import java.util.List;
import java.util.Map;

import egovframework.let.cop.bbs.service.EgovBBSManageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openapitools.client.ApiClient;
import org.openapitools.client.api.EgovBbsManageApiControllerApi;
import org.openapitools.client.api.EgovMainApiControllerApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static egovframework.com.consumer.HomepageContractTest.BOARD;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "Globals.DbType=hsql"})
class GeneratedConsumerTest {
    @LocalServerPort int port;
    @Autowired EgovBBSManageService boards;
    private ApiClient client;

    @BeforeEach
    void connect() {
        assertEquals(System.getProperty("spring-boot.version"), SpringBootVersion.getVersion());
        client = new ApiClient().setBasePath("http://127.0.0.1:" + port);
    }

    @Test
    void legacyDocumentReadsHomepageAndArticle() throws Exception {
        var article = HomepageContractTest.insert(boards, BOARD, "공공서비스 이용 안내");
        var home = new EgovMainApiControllerApi(client).getMgtMainPage();
        assertEquals(200, home.getResultCode());
        assertEquals("성공했습니다.", home.getResultMessage());
        var notices = assertInstanceOf(List.class, home.getResult().get("notiList"));
        var first = assertInstanceOf(Map.class, notices.get(0));
        assertEquals(article.getNttId(), assertInstanceOf(Number.class, first.get("nttId")).longValue());
        var detail = new EgovBbsManageApiControllerApi(client).selectBoardArticle(BOARD, Long.toString(article.getNttId()));
        assertEquals(200, detail.getResultCode());
        var board = detail.getResult().getBoardVO();
        assertEquals(article.getNttId(), board.getNttId());
        assertEquals(article.getNttSj(), board.getNttSj());
        assertEquals(first.get("nttSj"), board.getNttSj());
    }

    @Test
    void legacyDocumentReadsMissingArticle() {
        var response = new EgovBbsManageApiControllerApi(client).selectBoardArticle(BOARD, "999999999");
        assertEquals(404, response.getResultCode());
        assertEquals("요청한 정보를 찾을 수 없습니다.", response.getResultMessage());
        assertNull(response.getResult());
    }
}
