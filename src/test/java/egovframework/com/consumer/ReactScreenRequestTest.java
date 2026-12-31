package egovframework.com.consumer;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import egovframework.com.cmm.LoginVO;
import egovframework.com.jwt.EgovJwtTokenUtil;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** React 화면은 조회 응답을 그대로 펼쳐 수정 요청으로 돌려보냅니다. 이전 Boot와 Boot 4가 같은 요청을 받아야 합니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "Globals.DbType=hsql",
                "Globals.fileStorePath=${user.dir}/target/react-files"})
class ReactScreenRequestTest {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort int port;
    @Autowired EgovJwtTokenUtil tokens;

    private String admin() {
        return admin("admin");
    }

    private String admin(String id) {
        var admin = new LoginVO();
        admin.setId(id);
        admin.setName("관리자");
        admin.setUserSe("USR");
        admin.setUniqId("USRCNFRM_00000000000");
        admin.setGroupNm("ROLE_ADMIN");
        return "ACCESS_TOKEN=" + tokens.generateToken(admin);
    }

    private HttpResponse<String> send(String method, String path, String cookie, String type, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(45)).header("Accept", "application/json").header("Content-Type", type)
                .method(method, HttpRequest.BodyPublishers.ofString(body, UTF_8));
        if (cookie != null) request.header("Cookie", cookie);
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString(UTF_8));
    }

    private JSONObject call(String method, String path, String cookie, JSONObject body) throws Exception {
        var response = send(method, path, cookie, "application/json", body == null ? "" : body.toString());
        assertEquals(200, response.statusCode(), method + " " + path + " " + response.body());
        var json = new JSONObject(response.body());
        assertEquals(200, json.getInt("resultCode"), method + " " + path + " " + response.body());
        return json;
    }

    private JSONObject form(String path, String cookie, String... parts) throws Exception {
        return submit("POST", path, cookie, parts);
    }

    private JSONObject submit(String method, String path, String cookie, String... parts) throws Exception {
        var body = new StringBuilder();
        for (String part : parts) body.append("--react\r\nContent-Disposition: form-data; ").append(part).append("\r\n");
        var response = send(method, path, cookie, "multipart/form-data; boundary=react", body + "--react--\r\n");
        assertEquals(200, response.statusCode(), response.body());
        var json = new JSONObject(response.body());
        assertEquals(200, json.getInt("resultCode"), response.body());
        return json;
    }

    private static String field(String name, String value) {
        return "name=\"" + name + "\"\r\n\r\n" + value;
    }

    private static void assertOnlyChanged(JSONObject before, JSONObject after, String... changed) throws Exception {
        var expected = new JSONObject(before.toString());
        for (String name : changed) expected.put(name, after.get(name));
        JSONAssert.assertEquals(expected, after, JSONCompareMode.STRICT);
    }

    @Test
    void boardMasterEditSendsBackTheRetrievedDetail() throws Exception {
        String path = "/bbsMaster/BBSMSTR_BBBBBBBBBBBB";
        var before = call("GET", path, admin(), null).getJSONObject("result");
        var edited = new JSONObject(before.toString()).put("bbsIntrcn", "수정한 소개").put("posblAtchFileNumber", "3");
        call("PUT", path, admin(), edited);
        var after = call("GET", path, admin(), null).getJSONObject("result");
        assertEquals("수정한 소개", after.getString("bbsIntrcn"));
        assertEquals(3, after.getInt("posblAtchFileNumber"));
        assertOnlyChanged(before, after, "bbsIntrcn", "posblAtchFileNumber");
    }

    @Test
    void boardUsageEditSendsBackTheRetrievedDetail() throws Exception {
        String detail = "/bbsUseInf/SYSTEM_DEFAULT_BOARD/BBSMSTR_BBBBBBBBBBBB";
        var before = call("GET", detail, admin(), null).getJSONObject("result").getJSONObject("bdUseVO");
        assertEquals("Y", before.getString("useAt"));
        call("PUT", "/bbsUseInf/BBSMSTR_BBBBBBBBBBBB", admin(), new JSONObject(before.toString()).put("useAt", "N"));
        var after = call("GET", detail, admin(), null).getJSONObject("result").getJSONObject("bdUseVO");
        assertEquals("N", after.getString("useAt"));
        assertOnlyChanged(before, after, "useAt");
        call("PUT", "/bbsUseInf/BBSMSTR_BBBBBBBBBBBB", admin(), new JSONObject(before.toString()).put("useAt", "Y"));
    }

    @Test
    void memberCanEditAndWithdrawFromTheRetrievedDetail() throws Exception {
        String id = "reactuser";
        String password = "react-" + System.nanoTime();
        form("/etc/member_insert", null, field("mberId", id), field("password", password), field("mberNm", "가입자"),
                field("checkIdResult", "사용 가능한 아이디입니다."));
        String cookie = login(id, password);

        var before = call("GET", "/mypage", cookie, null).getJSONObject("result").getJSONObject("mberManageVO");
        assertFalse(before.has("password"));
        // 화면은 비밀번호를 비워 두면 빈 문자열을 보내고, 중복 확인 문구도 함께 남깁니다.
        var edited = new JSONObject(before.toString()).put("mberNm", "바꾼이름").put("password", "")
                .put("checkIdResult", "사용 가능한 아이디입니다.");
        call("PUT", "/mypage/update", cookie, edited);
        cookie = login(id, password);
        var after = call("GET", "/mypage", cookie, null).getJSONObject("result").getJSONObject("mberManageVO");
        assertEquals("바꾼이름", after.getString("mberNm"));

        String detail = "/members/update/" + before.getString("uniqId");
        var member = call("GET", detail, admin(), null).getJSONObject("result").getJSONObject("mberManageVO");
        call("PUT", "/members/update", admin(), new JSONObject(member.toString()).put("mberNm", "관리자수정").put("password", ""));
        var managed = call("GET", detail, admin(), null).getJSONObject("result").getJSONObject("mberManageVO");
        assertEquals("관리자수정", managed.getString("mberNm"));
        assertOnlyChanged(member, managed, "mberNm");

        call("PUT", "/mypage/delete", login(id, password), new JSONObject(managed.toString()).put("password", ""));
        var withdrawn = call("GET", detail, admin(), null).getJSONObject("result").getJSONObject("mberManageVO");
        assertEquals("D", withdrawn.getString("mberSttus"));
    }

    @Test
    void attachmentAndArticleDeletionUseRetrievedIdentifiers() throws Exception {
        String board = "BBSMSTR_AAAAAAAAAAAA";
        form("/board", admin(), field("bbsId", board), field("nttSj", "첨부 삭제 확인"), field("nttCn", "본문"),
                "name=\"file_0\"; filename=\"note.png\"\r\nContent-Type: image/png\r\n\r\n첨부 내용");
        var row = call("GET", "/board?bbsId=" + board + "&pageIndex=1", admin(), null)
                .getJSONObject("result").getJSONArray("resultList").getJSONObject(0);
        assertEquals("첨부 삭제 확인", row.getString("nttSj"));
        Object nttId = row.get("nttId");
        assertInstanceOf(Number.class, nttId);
        String path = "/board/" + board + "/" + nttId;
        var result = call("GET", path, admin(), null).getJSONObject("result");
        var file = result.getJSONArray("resultFiles").getJSONObject(0);
        var download = HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/file?atchFileId="
                + URLEncoder.encode(file.getString("atchFileId"), UTF_8) + "&fileSn=" + file.get("fileSn")))
                .header("Cookie", admin()).build(), HttpResponse.BodyHandlers.ofString(UTF_8));
        assertEquals(200, download.statusCode());
        assertEquals("첨부 내용", download.body());
        // 화면은 목록의 숫자 게시글 번호를 문자열 필드로 받는 삭제 요청에 그대로 넣습니다.
        call("POST", "/file", admin(), new JSONObject().put("atchFileId", file.getString("atchFileId"))
                .put("fileSn", file.get("fileSn")).put("bbsId", board).put("nttId", nttId));
        assertEquals(0, call("GET", path, admin(), null).getJSONObject("result").getJSONArray("resultFiles").length());
        call("PATCH", path, admin(), new JSONObject().put("atchFileId", file.getString("atchFileId")));
        var articles = call("GET", "/board?bbsId=" + board + "&pageIndex=1", admin(), null)
                .getJSONObject("result").getJSONArray("resultList");
        for (int i = 0; i < articles.length(); i++) {
            var article = articles.getJSONObject(i);
            if (nttId.equals(article.get("nttId"))) assertEquals("N", article.getString("useAt"));
        }
    }

    @Test
    void administratorPasswordChangeUsesUnderscoredNames() throws Exception {
        String id = "reactadmin";
        String password = "old-" + System.nanoTime();
        String changed = "new-" + System.nanoTime();
        form("/etc/member_insert", null, field("mberId", id), field("password", password), field("mberNm", "관리자후보"));
        login(id, password);
        call("PATCH", "/admin/password", admin(id), new JSONObject().put("old_password", password).put("new_password", changed));
        login(id, changed);
        var rejected = send("PATCH", "/admin/password", admin(id), "application/json",
                new JSONObject().put("old_password", password).put("new_password", changed).toString());
        assertEquals(200, rejected.statusCode());
        assertEquals(800, new JSONObject(rejected.body()).getInt("resultCode"));
    }

    @Test
    void scheduleEditAndAttachmentDeletionUseTheRetrievedDetail() throws Exception {
        String today = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        form("/schedule", admin(), field("schdulKindCode", "2"), field("schdulSe", "1"), field("schdulIpcrCode", "A"), field("reptitSeCode", "1"),
                field("schdulNm", "첨부 일정"), field("schdulCn", "일정 내용"),
                field("schdulBgnde", today + "143000"), field("schdulEndde", today + "160000"),
                "name=\"file_0\"; filename=\"plan.png\"\r\nContent-Type: image/png\r\n\r\n일정 첨부");
        var rows = call("GET", "/schedule/daily?year=" + today.substring(0, 4) + "&month=" + (LocalDate.now().getMonthValue() - 1)
                + "&date=" + LocalDate.now().getDayOfMonth(), null, null).getJSONObject("result").getJSONArray("resultList");
        String id = null;
        for (int i = 0; i < rows.length(); i++) {
            if ("첨부 일정".equals(rows.getJSONObject(i).optString("schdulNm"))) id = rows.getJSONObject(i).getString("schdulId");
        }
        assertNotNull(id, rows.toString());
        String path = "/schedule/" + id;
        var result = call("GET", path, admin(), null).getJSONObject("result");
        var detail = result.getJSONObject("scheduleDetail");
        assertTrue(detail.getString("schdulBgnde").startsWith(today + "1430"), detail.toString());
        assertTrue(detail.getString("schdulEndde").startsWith(today + "1600"), detail.toString());
        submit("PUT", path, admin(), formFields(detail, "schdulNm", "바꾼 일정").toArray(String[]::new));
        var edited = call("GET", path, admin(), null).getJSONObject("result");
        assertEquals("바꾼 일정", edited.getJSONObject("scheduleDetail").getString("schdulNm"));
        assertOnlyChanged(detail, edited.getJSONObject("scheduleDetail"), "schdulNm", "lastUpdusrPnttm");
        var file = edited.getJSONArray("resultFiles").getJSONObject(0);
        call("POST", "/file", admin(), new JSONObject().put("atchFileId", file.getString("atchFileId"))
                .put("fileSn", file.get("fileSn")).put("schdulId", id));
        assertEquals(0, call("GET", path, admin(), null).getJSONObject("result").getJSONArray("resultFiles").length());
        call("DELETE", path, admin(), null);
        var missing = new JSONObject(send("GET", path, admin(), "application/json", "").body());
        assertEquals(404, missing.getInt("resultCode"));
    }

    @Test
    void articleEditAndReplySendBackTheRetrievedArticle() throws Exception {
        String board = "BBSMSTR_BBBBBBBBBBBB";
        form("/board", admin(), field("bbsId", board), field("nttSj", "첨부 없는 글"), field("nttCn", "원래 본문"));
        Object id = articles(board).getJSONObject(0).get("nttId");
        String path = "/board/" + board + "/" + id;
        var article = call("GET", path, admin(), null).getJSONObject("result").getJSONObject("boardVO");
        assertEquals("첨부 없는 글", article.getString("nttSj"));

        // 첨부가 없던 글에 파일을 추가하면 새 첨부 묶음이 이 글에만 연결됩니다.
        var edit = formFields(article, "nttCn", "바꾼 본문");
        edit.add("name=\"file_0\"; filename=\"added.png\"\r\nContent-Type: image/png\r\n\r\n추가 첨부");
        submit("PUT", "/board/" + id, admin(), edit.toArray(String[]::new));
        var edited = call("GET", path, admin(), null).getJSONObject("result");
        assertEquals("바꾼 본문", edited.getJSONObject("boardVO").getString("nttCn"));
        assertEquals("첨부 없는 글", edited.getJSONObject("boardVO").getString("nttSj"));
        assertEquals(1, edited.getJSONArray("resultFiles").length());
        assertEquals("added.png", edited.getJSONArray("resultFiles").getJSONObject(0).getString("orignlFileNm"));

        var reply = new JSONObject(edited.getJSONObject("boardVO").toString())
                .put("nttSj", "RE: 첨부 없는 글").put("inqireCo", 0).put("atchFileId", "");
        form("/boardReply", admin(), formFields(reply, "nttCn", "답글 본문").toArray(String[]::new));
        var rows = articles(board);
        JSONObject saved = null;
        for (int i = 0; i < rows.length(); i++) {
            if ("RE: 첨부 없는 글".equals(rows.getJSONObject(i).getString("nttSj"))) saved = rows.getJSONObject(i);
        }
        assertNotNull(saved, rows.toString());
        var detail = call("GET", "/board/" + board + "/" + saved.get("nttId"), admin(), null)
                .getJSONObject("result").getJSONObject("boardVO");
        assertEquals("답글 본문", detail.getString("nttCn"));
        assertEquals(id.toString(), detail.getString("parnts"));
        assertEquals("1", detail.getString("replyLc"));
    }

    private JSONArray articles(String board) throws Exception {
        return call("GET", "/board?bbsId=" + board + "&pageIndex=1", admin(), null)
                .getJSONObject("result").getJSONArray("resultList");
    }

    /** 화면처럼 조회한 속성을 폼으로 옮기고 한 값만 바꿉니다. 값이 없는 속성은 보내지 않습니다. */
    private static List<String> formFields(JSONObject source, String changed, String value) throws Exception {
        var parts = new ArrayList<String>();
        for (var names = source.keys(); names.hasNext(); ) {
            String name = (String) names.next();
            if (name.equals(changed)) parts.add(field(name, value));
            else if (!source.isNull(name)) parts.add(field(name, source.get(name).toString()));
        }
        return parts;
    }

    private String login(String id, String password) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest((id + password).getBytes(UTF_8));
        var body = new JSONObject().put("id", id).put("password", Base64.getEncoder().encodeToString(digest)).put("userSe", "USR");
        var response = send("POST", "/auth/login-jwt", null, "application/json", body.toString());
        assertEquals(200, response.statusCode());
        assertEquals(200, new JSONObject(response.body()).getInt("resultCode"), "로그인 실패");
        return response.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("ACCESS_TOKEN="))
                .findFirst().orElseThrow().split(";", 2)[0];
    }
}
