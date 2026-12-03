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
        verify(sso, never()).buildAuthorizeUrl(anyString());
    }

    @Test
    void configuredSsoRedirectsToProvider() throws Exception {
        SsoOidcService sso = mock(SsoOidcService.class);
        when(sso.enabled()).thenReturn(true);
        when(sso.buildAuthorizeUrl("http://localhost/api/auth/sso/callback"))
                .thenReturn("https://identity.example/oauth2/authorize");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new SsoAuthController(mock(AuthService.class), sso)).build();
        mvc.perform(get("/api/auth/sso/login"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("https://identity.example/oauth2/authorize"));
    }
}
