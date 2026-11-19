package com.example.taskmanager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
            String database = rs.getString(1);
            // 只拦「连回开发库」这一种情况：测试库叫 task_manager_test，
            // 但预演、CI 之类的合法场景可能用 task_manager_8 这种名字，不该被挡住
            assertNotEquals("task_manager", database,
                    "测试连到开发库了，检查 src/test/resources/application.properties");
            assertTrue(database.startsWith("task_manager_"),
                    "测试库名应是 task_manager_ 前缀的独立库，实际是 " + database);
        }
    }
}
