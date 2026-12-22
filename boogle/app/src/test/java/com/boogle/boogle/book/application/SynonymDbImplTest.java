package com.boogle.boogle.book.application;

import com.boogle.boogle.TestcontainersConfiguration;
import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;
import com.boogle.boogle.search.infra.SearchSynonymRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// DB 동의어 관리를 실제 PostgreSQL에서 확인한다 (테이블은 Hibernate, db/search/*.sql 순서로 만들어진다)
@SpringBootTest(properties = {
        "search.es.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.defer-datasource-initialization=true",
        "spring.sql.init.mode=always",
        "spring.sql.init.data-locations=file:../db/search/*.sql"
})
@Import(TestcontainersConfiguration.class)
class SynonymDbImplTest {

    @Autowired
    private SynonymDbImpl synonymDb;

    @Autowired
    private SearchSynonymRepository repository;

    // 다른 테스트가 초기값 규칙을 쓰므로 끝나면 초기값 상태로 되돌린다
    @AfterEach
    void restoreSeed() throws Exception {
        repository.deleteAll();
        synonymDb.createIfAbsent();
    }

    @Test
    @DisplayName("앱이 시작할 때 비어 있던 테이블을 synonyms.txt로 채운다")
    void seeded_on_startup() {
        assertThat(synonymDb.findAll()).extracting(SynonymRuleResponse::id).containsExactly("java", "python", "react");
        assertThat(synonymDb.findAll()).filteredOn(rule -> rule.id().equals("react"))
                .extracting(SynonymRuleResponse::synonyms).containsExactly("react, 리액트, 리악트, 리엑트");
    }

    @Test
    @DisplayName("규칙이 하나라도 있으면 초기값으로 덮어쓰지 않는다")
    void keep_existing_rules() throws Exception {
        repository.deleteAll();
        synonymDb.save("go", "go, 고랭");

        assertThat(synonymDb.createIfAbsent()).isFalse();
        assertThat(synonymDb.findAll()).extracting(SynonymRuleResponse::id).containsExactly("go");
    }

    @Test
    @DisplayName("같은 규칙 ID로 저장하면 내용을 바꾸고, 삭제하면 목록에서 빠진다")
    void save_update_delete() {
        synonymDb.save("go", "go, 고랭");
        synonymDb.save("go", " go, 고랭, golang ");

        assertThat(synonymDb.findAll()).filteredOn(rule -> rule.id().equals("go"))
                .extracting(SynonymRuleResponse::synonyms).containsExactly("go, 고랭, golang");

        synonymDb.delete("go");

        assertThat(synonymDb.findAll()).extracting(SynonymRuleResponse::id).doesNotContain("go");
    }

    @Test
    @DisplayName("잘못된 규칙 ID·형식, 너무 긴 동의어, 없는 규칙 삭제는 400(IllegalArgumentException)으로 막는다")
    void reject_invalid_requests() {
        assertThatThrownBy(() -> synonymDb.save("리액트 규칙", "react, 리액트")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymDb.save("react", "react")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymDb.save("react", "react =>")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymDb.save("long", "a, " + "b".repeat(1000))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymDb.delete("no-such-rule")).isInstanceOf(IllegalArgumentException.class);
    }
}
