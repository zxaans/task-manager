package com.example.taskmanager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 防护断言：测试必须跑在独立库里。
 *
 * 为什么要有这条：库名改回开发库时，业务测试照样全绿（顶多把演示数据写脏、
 * 把 admin 的密码改掉），只有线上才会发现不对。把「跑在哪个库」变成一条断言，
 * 误改会当场红，而不是静默污染。
 */
@SpringBootTest
@TestPropertySource(properties = "jwt.secret=test-only-secret-key-0123456789abcdef")
class DatabaseIsolationTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void testsMustRunOnDedicatedDatabase() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT DATABASE()")) {
            rs.next();
            assertEquals("task_manager_test", rs.getString(1),
                    "测试连到开发库了，检查 src/test/resources/application.properties");
        }
    }
}
