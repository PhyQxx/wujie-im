package com.wujie.im.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wujie.im.util.AesUtil;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MessageCryptoFilterTest {
    private final ObjectMapper json = new ObjectMapper();
    private final AesUtil aes = new AesUtil();
    private final MessageCryptoFilter filter = new MessageCryptoFilter(aes, json);

    @Test
    void skipsGetBodylessPostAndFormRequests() throws Exception {
        var get = new MockHttpServletRequest("GET", "/api/conversation/list/1");
        var noBody = new MockHttpServletRequest("POST", "/api/robot/regenerate/1");
        noBody.setContentType("application/json");
        noBody.setContent(new byte[0]);
        var form = new MockHttpServletRequest("PUT", "/api/group/mute-all/1");
        form.setContentType("application/x-www-form-urlencoded");
        form.setContent("mute=true".getBytes(StandardCharsets.UTF_8));

        for (var request : new MockHttpServletRequest[]{get, noBody, form}) {
            filter.doFilter(request, new MockHttpServletResponse(), (passed, response) -> assertSame(request, passed));
        }
    }

    @Test
    void leavesPlainJsonAndBlankBodiesUnchanged() throws Exception {
        for (String input : new String[]{"  ", "{\"content\":\"你好\", \"meta\":null}"}) {
            filter.doFilter(jsonPost(input), new MockHttpServletResponse(), (passed, response) ->
                    assertEquals(input, new String(passed.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));
        }
    }

    @Test
    void unwrapsEncryptedSyncRequests() throws Exception {
        String plain = "{\"changes\":[{\"preferences\":{\"draft\":\"你好\\n世界\"}}]}";
        String envelope = json.writeValueAsString(Map.of("data", aes.encrypt(plain)));
        filter.doFilter(jsonPost(envelope), new MockHttpServletResponse(), (passed, response) ->
                assertEquals(json.readTree(plain), json.readTree(passed.getInputStream())));
    }

    @Test
    void returnsBadRequestForAnEncryptedNonObjectBody() throws Exception {
        String envelope = json.writeValueAsString(Map.of("data", aes.encrypt("[]")));
        var response = new MockHttpServletResponse();
        filter.doFilter(jsonPost(envelope), response, (request, passed) -> fail("Invalid envelope reached the controller"));
        assertEquals(400, response.getStatus());
        assertEquals(400, json.readTree(response.getContentAsByteArray()).path("code").asInt());
    }

    private MockHttpServletRequest jsonPost(String content) {
        var request = new MockHttpServletRequest("POST", "/api/conversation/personal-state/sync");
        request.setContentType("application/json;charset=UTF-8");
        request.setContent(content.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
