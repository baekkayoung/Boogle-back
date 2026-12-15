package com.boogle.boogle;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;

/**
 * 테스트용 PostgreSQL(+pg_bigm)을 Docker로 띄운다. 테스트가 끝나면 컨테이너는 지워진다.
 * 이미지는 로컬·배포와 같은 Dockerfile-pg로 만들고, 다음 실행부터는 만든 이미지를 재사용한다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final String IMAGE_NAME = "boogle-postgres-bigm-test";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        // Dockerfile-pg는 다른 파일을 복사하지 않으므로 Dockerfile 하나만 빌드 재료로 보낸다
        // (폴더 전체를 보내면 Gradle이 쓰고 있는 build 폴더 파일에 막혀 실패한다)
        String image = new ImageFromDockerfile(IMAGE_NAME, false)
                .withFileFromPath("Dockerfile", Path.of("../Dockerfile-pg"))
                .get();
        return new PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"));
    }
}
