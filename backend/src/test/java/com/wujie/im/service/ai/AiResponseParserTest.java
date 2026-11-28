package com.wujie.im.service.ai;

import com.wujie.im.exception.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiResponseParserTest {
    @Test void rejectsMalformedAndEmptySuccessResponses() {
        for (String response : new String[]{"not-json", "{}", "{\"error\":\"provider failure\"}"}) {
            assertThrows(BusinessException.class, () -> AiResponseParser.content(response));
        }
        long[] tokens = {0};
        AiResponseParser.content("{\"choices\":[{\"message\":{\"content\":\"hello\"}}],\"usage\":{\"total_tokens\":42}}", value -> tokens[0] = value);
        assertEquals(42, tokens[0]);
        assertEquals("hello", AiResponseParser.content("{\"choices\":[{\"message\":{\"content\":\"hello\"}}]}"));
    }
}
