package com.boogle.boogle;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// 테스트용 DB 컨테이너로 앱이 뜨는지, DB 검색 SQL(db/search)이 오류 없이 적용되는지 확인한다.
// Elasticsearch는 띄우지 않으므로 DB 검색 모드로 실행한다.
@SpringBootTest(properties = {
		"search.es.enabled=false",
		"spring.jpa.hibernate.ddl-auto=create-drop",
		"spring.jpa.defer-datasource-initialization=true",
		"spring.sql.init.mode=always",
		"spring.sql.init.data-locations=file:../db/search/*.sql"
})
@Import(TestcontainersConfiguration.class)
class BoogleApplicationTests {

	@Test
	void contextLoads() {
	}

}
