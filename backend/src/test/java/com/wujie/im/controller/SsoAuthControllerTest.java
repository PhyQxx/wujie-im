package com.wujie.im.controller;

import com.wujie.im.service.AuthService;
import com.wujie.im.service.SsoOidcService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.startsWith;

class SsoAuthControllerTest {
    @Test
    void unavailableSsoReturnsToLoginWithExplanation() throws Exception {
        SsoOidcService sso = mock(SsoOidcService.class);
        SsoAuthController controller = new SsoAuthController(mock(AuthService.class), sso);
        ReflectionTestUtils.setField(controller, "frontendUri", "http://im.example");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        for (String path : new String[]{"login", "callback"}) {
            mvc.perform(get("/api/auth/sso/" + path))
                    .andExpect(status().isFound())
                    .andExpect(header().string("Location", startsWith("http://im.example/login?sso_error=")));
        }
        verify(sso, never()).begin(anyString(), any());
    }

    @Test
    void configuredSsoRedirectsToProvider() throws Exception {
        SsoOidcService sso = mock(SsoOidcService.class);
        when(sso.enabled()).thenReturn(true);
        when(sso.begin("http://localhost/api/auth/sso/callback", null))
                .thenReturn(new SsoOidcService.Authorization("https://identity.example/oauth2/authorize",
                        "1234567890abcdef1234567890abcdef", "abcdef1234567890abcdef1234567890"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new SsoAuthController(mock(AuthService.class), sso)).build();
        mvc.perform(get("/api/auth/sso/login"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("https://identity.example/oauth2/authorize"))
                .andExpect(header().string("Set-Cookie", startsWith("wujie_sso_1234567890abcdef1234567890abcdef=")));
    }
}
