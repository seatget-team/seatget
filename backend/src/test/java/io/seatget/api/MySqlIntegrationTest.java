package io.seatget.api;

import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;

@Tag("mysql")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local-mysql")
@Import(MySqlIntegrationTest.Containers.class)
abstract class MySqlIntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	static class Containers {
		@Bean
		@ServiceConnection
		MySQLContainer mysql() {
			return new MySQLContainer("mysql:8.4");
		}
	}

	@Autowired
	protected MockMvc mvc;

	@Autowired
	protected JdbcTemplate jdbc;

	@BeforeEach
	void resetTestData(@Autowired MySQLContainer mysql) throws SQLException {
		// 전체 테이블을 비우기 전에 실제 연결 대상이 이 테스트의 임시 DB인지 확인한다.
		try (var connection = jdbc.getDataSource().getConnection()) {
			String target = connection.getMetaData().getURL().split("[?]", 2)[0];
			if (!target.equals(mysql.getJdbcUrl().split("[?]", 2)[0])) {
				throw new IllegalStateException("Expected the disposable MySQL test database");
			}
		}
		jdbc.update("DELETE FROM showtime_seat");
		jdbc.update("DELETE FROM showtime");
		jdbc.update("DELETE FROM seat");
		jdbc.update("DELETE FROM auditorium");
		jdbc.update("DELETE FROM theater");
		jdbc.update("DELETE FROM movie");
	}
}
