/**
 * TaskFlow 前端接口层
 *
 * 统一处理：JWT 注入、Result 解包、HTTP 401 跳登录、token 本地存储。
 * 页面直接使用 window.TaskApi。
 */
(function (global) {
  "use strict";

  var USER_KEY = "taskflow.user";
  var FLASH_KEY = "taskflow.flash";
  var SUPPRESS_KEY = "taskflow.suppressAutoLogin";

  // 从 <script src=".../js/api.js"> 反推 context-path，改端口或前缀时不用改代码
  var BASE = "/api";
  if (document.currentScript && document.currentScript.src) {
    var path = new URL(document.currentScript.src).pathname;
    BASE = path.replace(/\/js\/api\.js$/, "") || "";
  }

  function ApiError(message, code, status) {
    this.name = "ApiError";
    this.message = message;
    this.code = code;
    this.status = status;
  }
  ApiError.prototype = Object.create(Error.prototype);
  ApiError.prototype.constructor = ApiError;

  /* ---------------- 本地会话 ---------------- */

  /**
   * access token 只活在内存里，不进 localStorage
   *
   * 放在 localStorage 的话，一个有注入点的页面就能把凭证读走，再拿着它慢慢用
   * （配合 refresh Cookie 能一直续命）。内存里的东西页面一关就没了，XSS 只能
   * 借着当前会话发几个请求，偷不走"下次还能用"的凭证。
   * 代价：刷新页面 token 就丢，得用 refresh Cookie 重新换一张——多一次请求换一个
   * 长期风险，值。
   *
   * 用户展示信息（用户名/昵称/头像）不是凭证，继续放 localStorage，省掉页面加载时的空白。
   */
  var session = {
    token: null,
    expiresAt: 0
  };

  /**
   * 本页已经"退出"了
   *
   * 收到别的标签的登出广播时置位：本页可能还有一张在飞的 refresh 响应，
   * 它回来时不能再把 token 写回去，否则刚退出的页面会自己复活。
   * 用户显式登录（走 saveSession 且不是刷新来源）会把它重置。
   */
  var signedOut = false;

  /**
   * 多标签同步
   *
   * 两个收益，按重要性排：
   *   1. 登出/注销要一起走。Cookie 是全浏览器共享的，服务端清链后其他标签
   *      不收到通知就会继续拿着内存里那张还没过期的 token 干活。
   *   2. 少轮换一次。refresh 票是单次使用的，别的标签刷新成功后把新票同步过来，
   *      睡醒的后台标签就不用再拿旧票去换（旧票一旦过了 5 秒宽限就是重放，
   *      会触发整链作废）。这是减少撞车概率，不是唯一防线——防线是宽限本身。
   * BroadcastChannel 只在内存/进程间传，不落盘，不破坏"token 不进存储"这条。
   */
  var authChannel = null;
  if (typeof BroadcastChannel === "function") {
    authChannel = new BroadcastChannel("taskflow-auth");
    authChannel.onmessage = function (event) {
      var msg = event.data || {};
      if (msg.type === "token" && msg.token) {
        // 别的标签刚登录：这是一个新会话，本页的"已退出"状态要让位
        signedOut = false;
        session.token = msg.token;
        session.expiresAt = msg.expiresAt || 0;
        if (msg.user) localStorage.setItem(USER_KEY, JSON.stringify(msg.user));
        // 另一个标签刚登录/刷新成功：停在本页的登录页可以直接进工作台
        if (isAuthPage()) location.replace("app.html");
      } else if (msg.type === "user" && msg.user) {
        // 只写存储，不回调 updateUser：那会再广播一次，形成回环
        localStorage.setItem(USER_KEY, JSON.stringify(msg.user));
      } else if (msg.type === "logout") {
        signedOut = true;
        session.token = null;
        session.expiresAt = 0;
        localStorage.removeItem(USER_KEY);
        goLogin(msg.message || "已退出登录");
      }
    };
  }

  function broadcast(type, extra) {
    if (!authChannel) return;
    var msg = { type: type };
    if (extra) {
      Object.keys(extra).forEach(function (key) {
        msg[key] = extra[key];
      });
    }
    authChannel.postMessage(msg);
  }

  /**
   * @param {object} data   登录/注册/刷新接口的响应
   * @param {object} [options] fromRefresh=true 表示这张票来自后台刷新，
   *        本页已经退出（收到别的标签的登出广播）时不能把它写回去
   */
  function saveSession(data, options) {
    options = options || {};
    if (signedOut && options.fromRefresh) return;
    signedOut = false;

    session.token = data.token || null;
    session.expiresAt = data.expiresIn ? Date.now() + data.expiresIn * 1000 : 0;

    var previous = getUser() || {};
    // 登录/刷新响应里没有头像字段，别因为一次刷新把头衔刷没了
    var user = {
      username: data.username || previous.username || "",
      nickname: data.nickname || previous.nickname || "",
      avatar: previous.avatar || null,
      role: data.role === undefined ? (previous.role || 0) : data.role,
      mustChangePassword: data.mustChangePassword === undefined
        ? !!previous.mustChangePassword : !!data.mustChangePassword
    };
    localStorage.setItem(USER_KEY, JSON.stringify(user));
    broadcast("token", { token: session.token, expiresAt: session.expiresAt, user: user });
  }

  function updateUser(profile) {
    var current = getUser() || {};
    var merged = {
      username: profile.username || current.username || "",
      nickname: profile.nickname || current.nickname || "",
      // 头像可能是 null（回退昵称首字），null 也要照实存下来，别退回旧值
      avatar: profile.avatar || null,
      role: profile.role === undefined ? (current.role || 0) : profile.role,
      mustChangePassword: profile.mustChangePassword === undefined
        ? !!current.mustChangePassword : !!profile.mustChangePassword
    };
    localStorage.setItem(USER_KEY, JSON.stringify(merged));
    // 只同步展示信息，不广播 token：接收侧只写 localStorage，避免形成回环
    broadcast("user", { user: merged });
    return merged;
  }

  function getUser() {
    try {
      return JSON.parse(localStorage.getItem(USER_KEY) || "null");
    } catch (e) {
      return null;
    }
  }

  /**
   * 只清本页会话，不广播
   *
   * 用在 401 兜底：别的标签手里的 token 未必也过期了，不能替它们做决定。
   */
  function clearSession() {
    session.token = null;
    session.expiresAt = 0;
    localStorage.removeItem(USER_KEY);
  }

  /**
   * 主动退出/注销账号：本页清干净，并通知其他标签一起走
   *
   * 服务端那一步会作废 refresh 链，Cookie 是全浏览器共用的，
   * 所以其他标签收到通知后跳登录页，刷新也不会自动登录回来。
   */
  function signOut(message) {
    clearSession();
    // 别把字符串直接丢给 broadcast：Object.keys("已退出") 会拆成一个个字符
    broadcast("logout", { message: message || "已退出登录" });
  }

  function getToken() {
    return session.token;
  }

  function needsRefresh() {
    return !!(session.token && session.expiresAt && Date.now() > session.expiresAt - 60 * 1000);
  }

  var refreshPromise = null;

  /**
   * 用 refresh Cookie 换新的 access token
   *
   * 单飞：同一页面多个请求同时需要刷新时只发一次，避免并发轮换互相踩。
   * 失败时抛 ApiError，由调用方决定是否清会话跳登录。
   * 网络层失败也归一成 ApiError(status=0)：调用方要能区分"票没了"和"网断了"，
   * 否则 Wi-Fi 抖一下就会把还有效的会话清掉、把人踢回登录页。
   */
  function refreshSession() {
    if (refreshPromise) return refreshPromise;

    refreshPromise = fetch(BASE + "/auth/refresh", {
      method: "POST",
      headers: { Accept: "application/json" },
      credentials: "same-origin"
    })
      .catch(function () {
        throw new ApiError("网络连接失败，请确认服务是否正在运行", -1, 0);
      })
      .then(async function (response) {
        var text = await response.text();
        var payload = null;
        if (text) {
          try {
            payload = JSON.parse(text);
          } catch (e) {
            payload = null;
          }
        }
        if (!response.ok || !payload || payload.code !== 0 || !payload.data) {
          throw new ApiError(
            (payload && payload.message) || "登录已失效，请重新登录",
            (payload && payload.code) || 30012,
            response.status
          );
        }
        saveSession(payload.data, { fromRefresh: true });
        return payload.data;
      })
      .finally(function () {
        refreshPromise = null;
      });

    return refreshPromise;
  }

  /**
   * 确保页面上有一张能用的 access token
   *
   * 有就返回 true；没有（刚打开、刚刷新过页面）就拿 refresh Cookie 换一张。
   * 失败返回 false 而不在这里跳转：登录页要靠它判断"其实已经登录了"，
   * 工作台要靠它决定"该回登录页"，两边动作正好相反，不能写死。
   */
  function ensureSession() {
    if (session.token && (!session.expiresAt || Date.now() < session.expiresAt)) {
      return Promise.resolve(true);
    }
    return refreshSession()
      .then(function () {
        return true;
      })
      .catch(function () {
        // 换不到票就不再信任上一次留存的展示信息：公共机器上别让上一个用户的昵称挂着
        localStorage.removeItem(USER_KEY);
        return false;
      });
  }

  function isLoggedIn() {
    return !!session.token;
  }

  function isAuthPage() {
    var p = location.pathname;
    return p.endsWith("/") || p.endsWith("/index.html");
  }

  function goLogin(message) {
    if (message) sessionStorage.setItem(FLASH_KEY, message);
    // 已经在登录页就别来回跳
    if (!isAuthPage()) location.replace("index.html");
  }

  /**
   * 退出请求没送达时的止血
   *
   * 服务端没清 Cookie，登录页一探测就会用照样有效的票把人弹回工作台，
   * 变成"看着退出了、其实没退"。留一个标签级标记让登录页这次别自动进站，
   * 用户手动登录成功后清掉。
   */
  function suppressAutoLogin() {
    sessionStorage.setItem(SUPPRESS_KEY, "1");
  }

  function isAutoLoginSuppressed() {
    return sessionStorage.getItem(SUPPRESS_KEY) === "1";
  }

  function clearAutoLoginSuppressed() {
    sessionStorage.removeItem(SUPPRESS_KEY);
  }

  function takeFlash() {
    var message = sessionStorage.getItem(FLASH_KEY);
    if (message) sessionStorage.removeItem(FLASH_KEY);
    return message;
  }

  /* ---------------- 请求封装 ---------------- */

  async function request(path, options) {
    options = options || {};
    var method = options.method || "GET";
    var query = options.query || null;
    var auth = options.auth !== false;

    var url = BASE + path;
    if (query) {
      var params = new URLSearchParams();
      Object.keys(query).forEach(function (key) {
        var value = query[key];
        if (value !== undefined && value !== null && value !== "") {
          params.append(key, value);
        }
      });
      var qs = params.toString();
      if (qs) url += "?" + qs;
    }

    var headers = { Accept: "application/json" };
    if (options.body !== undefined) headers["Content-Type"] = "application/json";

    var token = auth ? getToken() : null;

    // 两件事合并处理：
    //   没 token（刚打开页面/刚刷新过，只有 Cookie）→ 先换一张，别直接判未登录
    //   有 token 但快过期 → 主动续，别让用户每 30 分钟撞一次"第一个请求等刷新"
    if (auth && (!token || needsRefresh())) {
      try {
        await refreshSession();
        token = getToken();
      } catch (e) {
        // 网络问题不等于会话失效：留着 token 让调用方显示"网络失败、可重试"，
        // 别把用户踢回登录页再让他重新输密码
        if (e.status === 0) throw e;
        clearSession();
        goLogin(e.message || "登录已失效，请重新登录");
        throw e;
      }
    }

    if (auth && !token) {
      goLogin("登录已失效，请重新登录");
      throw new ApiError("未登录", 30001, 401);
    }
    if (token) headers.Authorization = "Bearer " + token;

    var response;
    try {
      response = await fetch(url, {
        method: method,
        headers: headers,
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined
      });
    } catch (e) {
      throw new ApiError("网络连接失败，请确认服务是否正在运行", -1, 0);
    }

    var text = await response.text();
    var payload = null;
    if (text) {
      try {
        payload = JSON.parse(text);
      } catch (e) {
        payload = null;
      }
    }

    if (response.status === 401 && auth && !options._retried) {
      // access token 过期：先刷新一次，再重放原请求；刷新失败才真正退出
      try {
        await refreshSession();
        return request(path, Object.assign({}, options, { _retried: true }));
      } catch (e) {
        if (e.status === 0) throw e;
        clearSession();
        goLogin(e.message || "登录已失效，请重新登录");
        throw e;
      }
    }

    // 匿名接口的 401 不该动会话：它可能只是"这次登录失败"之类的边界响应，
    // 清掉共用存储会把别的标签一起拖下水
    if (response.status === 401 && auth) {
      clearSession();
      goLogin((payload && payload.message) || "登录已失效，请重新登录");
      throw new ApiError((payload && payload.message) || "登录已失效", (payload && payload.code) || 30001, 401);
    }

    if (!response.ok) {
      throw new ApiError(
        (payload && payload.message) || "请求失败（HTTP " + response.status + "）",
        (payload && payload.code) || response.status,
        response.status
      );
    }

    // 业务失败统一是 HTTP 200 + 非 0 code
    if (payload && typeof payload.code === "number" && payload.code !== 0) {
      throw new ApiError(payload.message || "操作失败", payload.code, response.status);
    }

    return payload ? payload.data : null;
  }

  var authApi = {
    login: function (body) {
      return request("/auth/login", { method: "POST", body: body, auth: false });
    },
    register: function (body) {
      return request("/auth/register", { method: "POST", body: body, auth: false });
    },
    me: function () {
      return request("/auth/me");
    },
    logout: function () {
      return request("/auth/logout", { method: "POST" });
    },
    // 改昵称/头像：只传要改的字段，头像要清空就传 clearAvatar=true
    updateProfile: function (body) {
      return request("/auth/profile", { method: "PUT", body: body });
    },
    // 改密码成功会返回新 token（旧 token 的版本号已经被顶掉），调用方记得 saveSession
    changePassword: function (body) {
      return request("/auth/password", { method: "PUT", body: body });
    },
    // 注销账号不可逆：密码 + 手打用户名，后端会连同该账号的任务一起删
    deleteAccount: function (body) {
      return request("/auth/account", { method: "DELETE", body: body });
    },
    // 忘记密码：用户名 + 恢复码 + 新密码，成功后需要重新登录
    resetWithRecovery: function (body) {
      return request("/auth/recovery/reset", { method: "POST", body: body, auth: false });
    },
    // 重新生成恢复码：要验当前密码；返回的是新码，旧码立刻作废
    regenerateRecoveryCode: function (body) {
      return request("/auth/recovery-code", { method: "POST", body: body });
    }
  };

  /* ---------------- 管理后台 ---------------- */

  var adminApi = {
    list: function (query) {
      return request("/admin/users", { query: query });
    },
    // 返回一次性临时密码；用户下次登录会被强制改密
    resetPassword: function (id) {
      return request("/admin/users/" + id + "/reset-password", { method: "POST" });
    },
    // 返回一次性新恢复码；旧码立刻作废
    resetRecoveryCode: function (id) {
      return request("/admin/users/" + id + "/reset-recovery-code", { method: "POST" });
    },
    updateStatus: function (id, status) {
      return request("/admin/users/" + id + "/status", {
        method: "PUT",
        body: { status: status }
      });
    }
  };

  var taskApi = {
    list: function (params) {
      return request("/tasks", { query: params });
    },
    get: function (id) {
      return request("/tasks/" + id);
    },
    statistics: function () {
      return request("/tasks/statistics");
    },
    create: function (body) {
      return request("/tasks", { method: "POST", body: body });
    },
    update: function (id, body) {
      return request("/tasks/" + id, { method: "PUT", body: body });
    },
    // 更新状态：循环任务传 2 表示"本期完成"，后端会写完成记录
    updateStatus: function (id, status) {
      return request("/tasks/" + id + "/status", {
        method: "PUT",
        query: { status: status }
      });
    },
    // 撤销循环任务某一期的完成；不传日期就是当前窗口
    undoCompletion: function (id, periodStartDate) {
      return request("/tasks/" + id + "/completion", {
        method: "DELETE",
        query: periodStartDate ? { periodStartDate: periodStartDate } : {}
      });
    },
    // 周期试算：只读，弹窗里 300ms 防抖调
    periodPreview: function (anchor, interval) {
      return request("/tasks/period-preview", {
        query: { anchor: anchor, interval: interval }
      });
    },
    // 删除高优先级任务要带密码；低/中传不传都行，后端直接忽略
    remove: function (id, password) {
      return request("/tasks/" + id, {
        method: "DELETE",
        body: password ? { password: password } : undefined
      });
    }
  };

  /* ---------------- 站内通知 ---------------- */

  var notificationApi = {
    list: function (params) {
      return request("/notifications", { query: params });
    },
    // 返回 { count: n }
    unreadCount: function () {
      return request("/notifications/unread-count");
    },
    markRead: function (id) {
      return request("/notifications/" + id + "/read", { method: "POST" });
    },
    markAllRead: function () {
      return request("/notifications/read-all", { method: "POST" });
    }
  };

  /* ---------------- 展示辅助 ---------------- */

  function escapeHtml(value) {
    if (value === null || value === undefined) return "";
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function parseDate(value) {
    if (!value) return null;
    if (Array.isArray(value)) {
      return new Date(
        value[0],
        (value[1] || 1) - 1,
        value[2] || 1,
        value[3] || 0,
        value[4] || 0,
        value[5] || 0
      );
    }
    var date = new Date(value);
    return isNaN(date.getTime()) ? null : date;
  }

  function pad(n) {
    return n < 10 ? "0" + n : String(n);
  }

  function formatDateTime(value) {
    var date = parseDate(value);
    if (!date) return "—";
    return (
      date.getFullYear() +
      "-" + pad(date.getMonth() + 1) +
      "-" + pad(date.getDate()) +
      " " + pad(date.getHours()) +
      ":" + pad(date.getMinutes())
    );
  }

  function formatRelative(value) {
    var date = parseDate(value);
    if (!date) return "—";
    var diff = Date.now() - date.getTime();
    if (diff < 60 * 1000) return "刚刚";
    if (diff < 60 * 60 * 1000) return Math.floor(diff / 60000) + " 分钟前";
    if (diff < 24 * 60 * 60 * 1000) return Math.floor(diff / 3600000) + " 小时前";
    if (diff < 48 * 60 * 60 * 1000) return "昨天 " + pad(date.getHours()) + ":" + pad(date.getMinutes());
    return formatDateTime(value);
  }

  var TOAST_ICONS = {
    success:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="m5 13 4 4L19 7"/></svg>',
    error:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 8v5"/><path d="M12 16h.01"/></svg>',
    info:
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 11v5"/><path d="M12 8h.01"/></svg>'
  };

  function toast(message, type) {
    var stack = document.getElementById("toastStack");
    if (!stack) return;
    type = type || "info";

    var el = document.createElement("div");
    el.className = "toast toast-" + type;
    el.setAttribute("role", "status");
    el.innerHTML = (TOAST_ICONS[type] || TOAST_ICONS.info) + "<span></span>";
    el.querySelector("span").textContent = message;
    stack.appendChild(el);

    setTimeout(function () {
      el.classList.add("is-leaving");
      setTimeout(function () {
        el.remove();
      }, 220);
    }, 2800);
  }

  global.TaskApi = {
    base: BASE,
    ApiError: ApiError,
    auth: authApi,
    admin: adminApi,
    tasks: taskApi,
    notifications: notificationApi,
    saveSession: saveSession,
    updateUser: updateUser,
    getUser: getUser,
    getToken: getToken,
    refreshSession: refreshSession,
    ensureSession: ensureSession,
    clearSession: clearSession,
    signOut: signOut,
    suppressAutoLogin: suppressAutoLogin,
    isAutoLoginSuppressed: isAutoLoginSuppressed,
    clearAutoLoginSuppressed: clearAutoLoginSuppressed,
    isLoggedIn: isLoggedIn,
    goLogin: goLogin,
    takeFlash: takeFlash,
    escapeHtml: escapeHtml,
    formatDateTime: formatDateTime,
    formatRelative: formatRelative,
    toast: toast
  };
})(window);
