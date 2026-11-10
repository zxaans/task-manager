package com.example.taskmanager.controller;

import com.example.taskmanager.constant.Constants;
import com.example.taskmanager.support.TestTokenBlacklistConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 编辑资料（昵称 + 预设头像）的接口测试
 *
 * 只改昵称或只改头像都合法，缺的字段保持原样；头像只能在 6 个预设里挑，
 * 想回到「用昵称首字」得显式 clearAvatar，不然分不清"不改"和"清空"。
 * 每个用例注册自己的临时账号，不动 admin 的资料。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(TestTokenBlacklistConfig.class)
@TestPropertySource(properties = "jwt.secret=" + AuthProfileTest.TEST_SECRET)
class AuthProfileTest {

    static final String TEST_SECRET = "test-only-secret-key-0123456789abcdef";

    private static final String USER = "profilecase01";
    private static final String PWD = "profilepass123";

    @Autowired
    private MockMvc mockMvc;

    /* ---------------- 昵称 ---------------- */

    @Test
    void nicknameOfTwoCodePointsShouldSucceed() throws Exception {
        String token = register();

        updateProfile(token, "{\"nickname\":\"阿鱼\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.nickname").value("阿鱼"));

        me(token).andExpect(jsonPath("$.data.nickname").value("阿鱼"));
    }

    @Test
    void nicknameOfTwentyCodePointsShouldSucceed() throws Exception {
        String token = register();
        String nickname = "鱼".repeat(20);

        updateProfile(token, "{\"nickname\":\"" + nickname + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.nickname").value(nickname));
    }

    @Test
    void nicknameOfOneCodePointShouldFail() throws Exception {
        String token = register();

        updateProfile(token, "{\"nickname\":\"鱼\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        me(token).andExpect(jsonPath("$.data.nickname").value(USER));
    }

    @Test
    void nicknameOfTwentyOneCodePointsShouldFail() throws Exception {
        String token = register();

        updateProfile(token, "{\"nickname\":\"" + "鱼".repeat(21) + "\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void nicknameWithEmojiShouldFail() throws Exception {
        String token = register();

        // emoji 在白名单外，顺便验证不会因为按 UTF-16 算长度把两个 emoji 当成 4 个字符放过去
        updateProfile(token, "{\"nickname\":\"鱼鱼🐋\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void nicknameWithSpaceShouldFail() throws Exception {
        String token = register();

        updateProfile(token, "{\"nickname\":\"阿 鱼\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    /* ---------------- 头像 ---------------- */

    @Test
    void presetAvatarShouldSucceed() throws Exception {
        String token = register();

        updateProfile(token, "{\"avatar\":\"whale-3\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andExpect(jsonPath("$.data.avatar").value("whale-3"));

        me(token).andExpect(jsonPath("$.data.avatar").value("whale-3"));
    }

    @Test
    void unknownAvatarShouldFail() throws Exception {
        String token = register();

        updateProfile(token, "{\"avatar\":\"whale-9\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        me(token).andExpect(jsonPath("$.data.avatar").value(nullValue()));
    }

    @Test
    void clearAvatarShouldFallBackToNickname() throws Exception {
        String token = register();
        updateProfile(token, "{\"avatar\":\"whale-1\"}")
                .andExpect(jsonPath("$.data.avatar").value("whale-1"));

        updateProfile(token, "{\"clearAvatar\":true}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        me(token).andExpect(jsonPath("$.data.avatar").value(nullValue()));
    }

    @Test
    void avatarAndClearAvatarTogetherShouldFail() throws Exception {
        String token = register();
        updateProfile(token, "{\"avatar\":\"whale-1\"}");

        updateProfile(token, "{\"avatar\":\"whale-2\",\"clearAvatar\":true}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));

        // 两个指令打架时一个都不执行，原来的头像还在
        me(token).andExpect(jsonPath("$.data.avatar").value("whale-1"));
    }

    /* ---------------- 部分更新与空请求 ---------------- */

    @Test
    void nicknameOnlyShouldKeepAvatar() throws Exception {
        String token = register();
        updateProfile(token, "{\"avatar\":\"whale-4\"}");

        updateProfile(token, "{\"nickname\":\"阿鱼二号\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        me(token)
                .andExpect(jsonPath("$.data.nickname").value("阿鱼二号"))
                .andExpect(jsonPath("$.data.avatar").value("whale-4"));
    }

    @Test
    void avatarOnlyShouldKeepNickname() throws Exception {
        String token = register();
        updateProfile(token, "{\"nickname\":\"阿鱼\"}");

        updateProfile(token, "{\"avatar\":\"whale-5\"}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));

        me(token)
                .andExpect(jsonPath("$.data.nickname").value("阿鱼"))
                .andExpect(jsonPath("$.data.avatar").value("whale-5"));
    }

    @Test
    void clearAvatarFalseAloneShouldBeRejected() throws Exception {
        String token = register();

        // clearAvatar=false 什么都不改，不能算"有字段"，否则等于允许一个空请求
        updateProfile(token, "{\"clearAvatar\":false}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void emptyRequestShouldBeRejected() throws Exception {
        String token = register();

        updateProfile(token, "{}")
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.PARAM_ERROR));
    }

    @Test
    void updateProfileWithoutTokenShouldBeUnauthorized() throws Exception {
        mockMvc.perform(put("/auth/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"阿鱼\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.UNAUTHORIZED));
    }

    /* ---------------- 工具方法 ---------------- */

    private String register() throws Exception {
        String response = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USER + "\",\"password\":\"" + PWD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.token");
    }

    private ResultActions updateProfile(String token, String body) throws Exception {
        return mockMvc.perform(put("/auth/profile")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions me(String token) throws Exception {
        return mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(Constants.ErrorCode.SUCCESS));
    }
}
