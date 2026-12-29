package com.cashme;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Atrás do proxy do Railway o Swagger precisa montar os links com https, senão o navegador bloqueia as chamadas. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiBehindProxyTest {

    @Autowired
    MockMvc mvc;

    @Test
    void contratoUsaOHttpsDoProxy() throws Exception {
        mvc.perform(get("/v3/api-docs").header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "backend-production-46a81dee.up.railway.app"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.servers[0].url").value("https://backend-production-46a81dee.up.railway.app"));
    }
}
