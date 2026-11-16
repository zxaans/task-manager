package com.example.taskmanager.constant;

/**
 * 系统常量类
 * 集中管理所有魔法数字、字符串常量，避免硬编码分散在业务代码中
 * 修改常量只需改这里，便于维护
 */
public class Constants {

    /**
     * HTTP 状态码
     */
    public static class HttpStatus {
        public static final int OK = 200;                    // 成功
        public static final int CREATED = 201;               // 创建成功
        public static final int BAD_REQUEST = 400;           // 请求参数错误
        public static final int UNAUTHORIZED = 401;          // 未授权
        public static final int FORBIDDEN = 403;             // 禁止访问
        public static final int NOT_FOUND = 404;             // 资源不存在
        public static final int CONFLICT = 409;              // 资源冲突
        public static final int PAYLOAD_TOO_LARGE = 413;     // 请求体过大
        public static final int INTERNAL_ERROR = 500;        // 服务器内部错误
        public static final int SERVICE_UNAVAILABLE = 503;   // 依赖服务不可用（Redis 等）
    }

    /**
     * 业务错误码
     * 约定：1xxxx 为通用错误，2xxxx 为任务相关错误
     */
    public static class ErrorCode {
        // 通用错误 10000-19999
        public static final int SUCCESS = 0;                 // 成功
        public static final int PARAM_ERROR = 10001;         // 参数校验失败
        public static final int NOT_FOUND = 10002;           // 资源不存在
        public static final int SYSTEM_ERROR = 19999;        // 系统内部错误

        // 任务相关错误 20000-29999
        public static final int TASK_NOT_FOUND = 20001;      // 任务不存在
        public static final int TASK_STATUS_INVALID = 20002; // 任务状态非法
        public static final int TASK_TITLE_EMPTY = 20003;    // 任务标题不能为空

        // 认证授权相关错误 30000-39999
        public static final int UNAUTHORIZED = 30001;        // 未登录或无权访问
        public static final int LOGIN_FAILED = 30002;        // 用户名或密码错误
        public static final int TOKEN_INVALID = 30003;       // token 非法（签名错误、格式错误）
        public static final int TOKEN_EXPIRED = 30004;       // token 已过期
        public static final int USERNAME_TAKEN = 30005;      // 用户名不可用（注册时被占用）
        public static final int TOKEN_REVOKED = 30006;       // token 已注销（命中黑名单）
        public static final int PASSWORD_WRONG = 30007;      // 密码校验失败（二次校验）
        public static final int PASSWORD_SAME = 30008;       // 新密码与旧密码相同
        public static final int TOKEN_STALE = 30009;         // token 版本过期（改密码或踢下线后）
        public static final int ACCOUNT_CONFIRM_MISMATCH = 30010; // 注销账号时用户名确认不匹配
        public static final int LOGIN_RATE_LIMITED = 30011;       // 登录失败次数过多，暂时锁定
        public static final int REFRESH_TOKEN_INVALID = 30012;    // refresh 缺失/查不到/单张票过期/宽限缓存未命中
        public static final int REFRESH_TOKEN_REUSED = 30013;     // 轮换后超过宽限期再次使用，整链作废
        public static final int REFRESH_SESSION_REVOKED = 30014;
        public static final int REGISTER_DISABLED = 30015;
        public static final int INVITE_CODE_WRONG = 30016;
        public static final int AUTH_SERVICE_UNAVAILABLE = 30017;  // 整条链已作废（改密/注销/禁用/家族到期）
        public static final int MUST_CHANGE_PASSWORD = 30018;      // 需要先修改密码
        public static final int ADMIN_REQUIRED = 30019;            // 需要管理员权限
        public static final int RECOVERY_CODE_INVALID = 30020;     // 用户名或恢复码无效（不区分）
        public static final int RECOVERY_RATE_LIMITED = 30021;     // 恢复码尝试次数过多
        public static final int ADMIN_SELF_ACTION = 30022;         // 不能对自己执行该操作
        public static final int USER_NOT_FOUND = 30023;            // 目标用户不存在
    }

    /**
     * 用户状态常量
     */
    public static class UserStatus {
        public static final int DISABLED = 0;   // 禁用
        public static final int ENABLED = 1;    // 启用
    }

    /**
     * 用户角色常量
     * 对应 sys_user.role；管理员由 ADMIN_USERNAME 在启动时提升，不自动建号
     */
    public static class UserRole {
        public static final int NORMAL = 0;
        public static final int ADMIN = 1;
    }

    /**
     * 任务状态常量
     * 使用整型存储，数据库存数字，代码用常量，避免魔法数字
     */
    public static class TaskStatus {
        public static final int TODO = 0;       // 待办
        public static final int DOING = 1;      // 进行中
        public static final int DONE = 2;       // 已完成

        /**
         * 校验状态是否合法
         * @param status 状态值
         * @return true=合法 false=非法
         */
        public static boolean isValid(int status) {
            return status == TODO || status == DOING || status == DONE;
        }

        /**
         * 获取状态描述
         * @param status 状态值
         * @return 状态中文描述
         */
        public static String getDesc(int status) {
            switch (status) {
                case TODO: return "待办";
                case DOING: return "进行中";
                case DONE: return "已完成";
                default: return "未知";
            }
        }
    }

    /**
     * 任务优先级常量
     * 删除验密跟着优先级走：低/中只做二次确认，高必须验登录密码
     */
    public static class TaskPriority {
        public static final int LOW = 0;        // 低
        public static final int MEDIUM = 1;     // 中（默认）
        public static final int HIGH = 2;       // 高

    }

    /**
     * 预设头像
     * 只允许挑这几个标识，不接受任意字符串：前端按标识画图，
     * 放开就等于允许用户塞进来一段前端解释不了的东西。
     */
    public static class UserAvatar {
        public static final String WHALE_1 = "whale-1";
        public static final String WHALE_2 = "whale-2";
        public static final String WHALE_3 = "whale-3";
        public static final String WHALE_4 = "whale-4";
        public static final String WHALE_5 = "whale-5";
        public static final String WHALE_6 = "whale-6";

        private static final java.util.Set<String> PRESETS = java.util.Set.of(
                WHALE_1, WHALE_2, WHALE_3, WHALE_4, WHALE_5, WHALE_6);

        /**
         * 校验是不是预设头像
         *
         * @param avatar 头像标识
         * @return true=是预设之一
         */
        public static boolean isValid(String avatar) {
            return avatar != null && PRESETS.contains(avatar);
        }
    }

    /**
     * 昵称规则
     * 长度按 Unicode 码点算，不按 UTF-16 长度：一个 emoji 是 2 个 char 但只有 1 个字，
     * 用 String#length 会把「🐋🐋」算成 4 个字，白名单虽然拦得住，规则本身也别留坑。
     */
    public static class Nickname {
        public static final int MIN_CODE_POINTS = 2;
        public static final int MAX_CODE_POINTS = 20;

        /**
         * 白名单：汉字、字母、数字、下划线、短横线
         * 刻意不放空格和标点，省得后面为「昵称里能不能有空格」再吵一轮
         */
        public static final String ALLOWED_PATTERN = "^[\\p{IsHan}A-Za-z0-9_-]+$";
    }

    /**
     * 周期任务规则
     * 窗口 = 锚点 + 区间天数，首尾相接；每天/每周只是 1 天/7 天的特例
     */
    public static class Period {
        public static final int MIN_INTERVAL_DAYS = 1;
        public static final int MAX_INTERVAL_DAYS = 365;

        /** 锚点允许范围：太早太晚都会让窗口序号算得没有意义 */
        public static final java.time.LocalDate MIN_ANCHOR = java.time.LocalDate.of(2000, 1, 1);
        public static final java.time.LocalDate MAX_ANCHOR = java.time.LocalDate.of(2099, 12, 31);

        /** 服务端统一按上海时区算"今天"，和 JDBC 的 serverTimezone 保持一致 */
        public static final java.time.ZoneId ZONE = java.time.ZoneId.of("Asia/Shanghai");
    }

    /**
     * 站内通知类型
     */
    public static class NotificationType {        /** 到点提醒：未读，进徽章 */
        public static final String TASK_REMIND = "TASK_REMIND";

        /** 超过 24 小时没发出去，作废留痕：写库时就是已读，不进徽章 */
        public static final String TASK_REMIND_MISSED = "TASK_REMIND_MISSED";
    }

    /**
     * 提醒扫描与通知保留
     */
    public static class Reminder {
        /** 超过这么久还没发出去，就不补发了，改写作废通知 */
        public static final int EXPIRE_HOURS = 24;

        /** 通知保留天数，到期连未读一起删 */
        public static final int RETENTION_DAYS = 90;

        /** 循环任务提前提醒的绝对上限：7 天 */
        public static final int MAX_BEFORE_MINUTES = 7 * 24 * 60;

        /** 一天的分钟数，校验「提前量不能超过区间长度」用 */
        public static final int MINUTES_PER_DAY = 24 * 60;
    }

    /**
     * 通知列表分页
     */
    public static class Notification {
        public static final int DEFAULT_PAGE_SIZE = 20;
        public static final int MAX_PAGE_SIZE = 50;
    }

    /**
     * 分页默认参数
     */
    public static class Page {
        public static final int DEFAULT_PAGE_NUM = 1;      // 默认页码
        public static final int DEFAULT_PAGE_SIZE = 10;    // 默认每页条数
        public static final int MAX_PAGE_SIZE = 100;       // 最大每页条数
        public static final int MAX_PAGE_NUM = 10000;      // 最大页码：挡住 pageNum=10000000 的深分页
    }

    /**
     * 通用字符串常量
     */
    public static class Str {
        public static final String UNKNOWN = "未知";       // 未知描述
    }
}