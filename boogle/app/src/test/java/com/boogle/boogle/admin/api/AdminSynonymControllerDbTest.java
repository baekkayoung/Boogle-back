package com.boogle.boogle.admin.api;

import com.boogle.boogle.TestcontainersConfiguration;
import com.boogle.boogle.book.application.SynonymService;
import com.boogle.boogle.global.error.GlobalExceptionHandler;
import com.boogle.boogle.search.infra.SearchSynonymRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// DB 검색 모드에서도 ES 모드와 같은 동의어 관리 API가 동작하는지 확인한다
// (권한 검사는 SecurityConfig가 하므로 여기서는 컨트롤러만 붙여 본다)
@SpringBootTest(properties = {
        "search.es.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.defer-datasource-initialization=true",
        "spring.sql.init.mode=always",
        "spring.sql.init.data-locations=file:../db/search/*.sql"
})
@Import(TestcontainersConfiguration.class)
class AdminSynonymControllerDbTest {

    @Autowired
    private AdminSynonymController controller;

    @Autowired
    private SynonymService synonymService;

    @Autowired
    private SearchSynonymRepository repository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void restoreSeed() throws Exception {
        repository.deleteAll();
        synonymService.createIfAbsent();
    }

    @Test
    @DisplayName("DB 모드에서도 동의어 규칙을 저장·조회·삭제한다")
    void save_find_delete() throws Exception {
        mockMvc.perform(put("/api/admin/search/synonyms/go")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"synonyms\": \"go, 고랭\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/search/synonyms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'go')].synonyms").value("go, 고랭"));

        mockMvc.perform(delete("/api/admin/search/synonyms/go"))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("형식이 잘못된 규칙은 400으로 거절한다")
    void reject_invalid_rule() throws Exception {
        mockMvc.perform(put("/api/admin/search/synonyms/go")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"synonyms\": \"go =>\"}"))
                .andExpect(status().isBadRequest());
    }
}
