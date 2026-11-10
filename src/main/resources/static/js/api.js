/**
 * TaskFlow 前端接口层
 *
 * 统一处理：JWT 注入、Result 解包、HTTP 401 跳登录、token 本地存储。
 * 页面直接使用 window.TaskApi。
 */
(function (global) {
  "use strict";

  var TOKEN_KEY = "taskflow.token";
  var USER_KEY = "taskflow.user";
  var FLASH_KEY = "taskflow.flash";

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

  function saveSession(data) {
    localStorage.setItem(TOKEN_KEY, data.token);
    localStorage.setItem(
      USER_KEY,
      JSON.stringify({
        username: data.username,
        nickname: data.nickname,
        expiresAt: data.expiresIn ? Date.now() + data.expiresIn * 1000 : null
      })
    );
  }

  function updateUser(profile) {
    var current = getUser() || {};
    var merged = {
      username: profile.username || current.username || "",
      nickname: profile.nickname || current.nickname || "",
      // 头像可能是 null（回退昵称首字），null 也要照实存下来，别退回旧值
      avatar: profile.avatar || null,
      expiresAt: current.expiresAt || null
    };
    localStorage.setItem(USER_KEY, JSON.stringify(merged));
    return merged;
  }

  function getUser() {
    try {
      return JSON.parse(localStorage.getItem(USER_KEY) || "null");
    } catch (e) {
      return null;
    }
  }

  function clearSession() {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
  }

  function getToken() {
    // 本地 expiresAt 只用来决定"该不该提前刷新"，不再直接判死会话：
    // 过期交给刷新流程处理，清了会话就没法续了。
    return localStorage.getItem(TOKEN_KEY);
  }

  function needsRefresh() {
    var user = getUser();
    return !!(user && user.expiresAt && Date.now() > user.expiresAt - 60 * 1000);
  }

  var refreshPromise = null;

  /**
   * 用 refresh Cookie 换新的 access token
   *
   * 单飞：同一页面多个请求同时需要刷新时只发一次，避免并发轮换互相踩。
   * 失败时抛 ApiError，由调用方决定是否清会话跳登录。
   */
  function refreshSession() {
    if (refreshPromise) return refreshPromise;

    refreshPromise = fetch(BASE + "/auth/refresh", {
      method: "POST",
      headers: { Accept: "application/json" },
      credentials: "same-origin"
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
        saveSession(payload.data);
        return payload.data;
      })
      .finally(function () {
        refreshPromise = null;
      });

    return refreshPromise;
  }

  function isLoggedIn() {
    return !!getToken();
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

    // access token 快过期就主动刷新，别让用户每 30 分钟撞一次"第一个请求等刷新"
    if (auth && token && needsRefresh()) {
      try {
        await refreshSession();
        token = getToken();
      } catch (e) {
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
        clearSession();
        goLogin(e.message || "登录已失效，请重新登录");
        throw e;
      }
    }

    if (response.status === 401) {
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
    tasks: taskApi,
    notifications: notificationApi,
    saveSession: saveSession,
    updateUser: updateUser,
    getUser: getUser,
    getToken: getToken,
    refreshSession: refreshSession,
    clearSession: clearSession,
    isLoggedIn: isLoggedIn,
    goLogin: goLogin,
    takeFlash: takeFlash,
    escapeHtml: escapeHtml,
    formatDateTime: formatDateTime,
    formatRelative: formatRelative,
    toast: toast
  };
})(window);
