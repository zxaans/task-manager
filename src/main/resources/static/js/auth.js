/**
 * 登录 / 注册页交互
 */
(function () {
  "use strict";

  var REMEMBER_KEY = "taskflow.rememberedUsername";
  var $ = function (id) {
    return document.getElementById(id);
  };

  var tabLogin = $("tabLogin");
  var tabRegister = $("tabRegister");
  var loginForm = $("loginForm");
  var registerForm = $("registerForm");
  var authTitle = $("authTitle");
  var authSubtitle = $("authSubtitle");

  var loginAlert = $("loginAlert");
  var loginAlertText = $("loginAlertText");
  var registerAlert = $("registerAlert");
  var registerAlertText = $("registerAlertText");

  var loginSubmit = $("loginSubmit");
  var registerSubmit = $("registerSubmit");

  /* ---------------- 已有登录态：直接进工作台 ---------------- */

  // access token 只在内存里，刚打开登录页时手上一张都没有：有没有会话要看
  // refresh Cookie。换不到就是真没登录，静默留在本页。
  // 上一轮退出请求没送达时会留一个抑制标记，这时不探测，否则还活着的 Cookie
  // 会把人立刻弹回工作台，变成"看着退出了其实没退"。
  if (!TaskApi.isAutoLoginSuppressed()) {
    TaskApi.ensureSession().then(function (ok) {
      if (ok) location.replace("app.html");
    });
  }

  var flash = TaskApi.takeFlash();
  if (flash) {
    showAlert(loginAlert, loginAlertText, flash);
  }

  /* ---------------- 登录 / 注册切换 ---------------- */

  function setTab(name) {
    var isRegister = name === "register";

    tabLogin.classList.toggle("is-active", !isRegister);
    tabRegister.classList.toggle("is-active", isRegister);
    tabLogin.setAttribute("aria-selected", String(!isRegister));
    tabRegister.setAttribute("aria-selected", String(isRegister));

    loginForm.hidden = isRegister;
    registerForm.hidden = !isRegister;

    authTitle.textContent = isRegister ? "创建你的账号" : "欢迎回来";
    authSubtitle.textContent = isRegister
      ? "填好账号信息，创建后直接进入工作台。"
      : "登录后继续管理你的任务。";

    if (history.replaceState) {
      history.replaceState(null, "", isRegister ? "#register" : location.pathname + location.search);
    }

    window.setTimeout(function () {
      var target = isRegister ? $("registerUsername") : $("loginUsername");
      if (target) target.focus();
    }, 40);
  }

  tabLogin.addEventListener("click", function () {
    setTab("login");
  });
  tabRegister.addEventListener("click", function () {
    setTab("register");
  });
  Array.prototype.forEach.call(document.querySelectorAll("[data-goto]"), function (btn) {
    btn.addEventListener("click", function () {
      setTab(btn.dataset.goto);
    });
  });

  if (location.hash === "#register") {
    setTab("register");
  }

  /* ---------------- 密码显示切换 ---------------- */

  Array.prototype.forEach.call(document.querySelectorAll(".password-toggle"), function (btn) {
    btn.addEventListener("click", function () {
      var input = $(btn.dataset.target);
      if (!input) return;
      var show = input.type === "password";
      input.type = show ? "text" : "password";
      btn.querySelector(".eye-open").hidden = show;
      btn.querySelector(".eye-closed").hidden = !show;
      btn.setAttribute("aria-label", show ? "隐藏密码" : "显示密码");
      btn.setAttribute("aria-pressed", String(show));
      input.focus();
    });
  });

  /* ---------------- 表单工具 ---------------- */

  function setError(fieldId, errorId, message) {
    var field = $(fieldId);
    var error = $(errorId);
    if (!field || !error) return;
    field.classList.toggle("is-invalid", !!message);
    error.textContent = message || "";
    var input = field.querySelector("input");
    if (input) input.setAttribute("aria-invalid", message ? "true" : "false");
  }

  function showAlert(box, textEl, message) {
    textEl.textContent = message;
    box.hidden = false;
  }

  function hideAlert(box) {
    box.hidden = true;
  }

  function setLoading(button, loading, label) {
    var labelEl = button.querySelector(".btn-label");
    if (!labelEl) return;
    if (loading) {
      button.dataset.originalLabel = labelEl.textContent;
      labelEl.textContent = label;
      var spinner = document.createElement("span");
      spinner.className = "spinner";
      button.prepend(spinner);
      button.classList.add("is-loading");
      button.disabled = true;
    } else {
      var existing = button.querySelector(".spinner");
      if (existing) existing.remove();
      if (button.dataset.originalLabel) labelEl.textContent = button.dataset.originalLabel;
      button.classList.remove("is-loading");
      button.disabled = false;
    }
  }

  function validateLogin() {
    var ok = true;
    var username = $("loginUsername").value.trim();
    var password = $("loginPassword").value;

    if (!username) {
      setError("loginUsernameField", "loginUsernameError", "请输入用户名");
      ok = false;
    } else {
      setError("loginUsernameField", "loginUsernameError", "");
    }

    if (!password) {
      setError("loginPasswordField", "loginPasswordError", "请输入密码");
      ok = false;
    } else {
      setError("loginPasswordField", "loginPasswordError", "");
    }

    return ok;
  }

  function validateRegister() {
    var ok = true;
    var username = $("registerUsername").value.trim();
    var nickname = $("registerNickname").value.trim();
    var password = $("registerPassword").value;
    var confirm = $("registerConfirm").value;

    if (!username) {
      setError("registerUsernameField", "registerUsernameError", "请输入用户名");
      ok = false;
    } else if (!/^[A-Za-z0-9_]{4,50}$/.test(username)) {
      setError("registerUsernameField", "registerUsernameError", "4-50 位，只能包含字母、数字、下划线");
      ok = false;
    } else {
      setError("registerUsernameField", "registerUsernameError", "");
    }

    if (nickname.length > 50) {
      setError("registerNicknameField", "registerNicknameError", "昵称不能超过 50 个字符");
      ok = false;
    } else {
      setError("registerNicknameField", "registerNicknameError", "");
    }

    if (!password) {
      setError("registerPasswordField", "registerPasswordError", "请输入密码");
      ok = false;
    } else if (password.length < 8 || password.length > 64) {
      setError("registerPasswordField", "registerPasswordError", "密码长度需在 8-64 位之间");
      ok = false;
    } else if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
      setError("registerPasswordField", "registerPasswordError", "密码需同时包含字母和数字");
      ok = false;
    } else {
      setError("registerPasswordField", "registerPasswordError", "");
    }

    if (!confirm) {
      setError("registerConfirmField", "registerConfirmError", "请再输入一次密码");
      ok = false;
    } else if (confirm !== password) {
      setError("registerConfirmField", "registerConfirmError", "两次输入的密码不一致");
      ok = false;
    } else {
      setError("registerConfirmField", "registerConfirmError", "");
    }

    return ok;
  }

  /* ---------------- 登录 ---------------- */

  var remembered = localStorage.getItem(REMEMBER_KEY);
  if (remembered) {
    $("loginUsername").value = remembered;
    $("rememberUsername").checked = true;
  }

  loginForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    hideAlert(loginAlert);
    if (!validateLogin()) return;

    setLoading(loginSubmit, true, "登录中…");
    try {
      var data = await TaskApi.auth.login({
        username: $("loginUsername").value.trim(),
        password: $("loginPassword").value
      });

      TaskApi.saveSession(data);
      // 手动登录成功：上一轮"退出没送达"留下的自动进站抑制到此解除
      TaskApi.clearAutoLoginSuppressed();
      if ($("rememberUsername").checked) {
        localStorage.setItem(REMEMBER_KEY, data.username);
      } else {
        localStorage.removeItem(REMEMBER_KEY);
      }
      location.replace("app.html");
    } catch (err) {
      showAlert(loginAlert, loginAlertText, err.message || "登录失败，请稍后重试");
      setLoading(loginSubmit, false);
    }
  });

  /* ---------------- 注册 ---------------- */

  registerForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    hideAlert(registerAlert);
    if (!validateRegister()) return;

    setLoading(registerSubmit, true, "创建中…");
    try {
      var nickname = $("registerNickname").value.trim();
      var invite = $("registerInvite") ? $("registerInvite").value.trim() : "";
      var data = await TaskApi.auth.register({
        username: $("registerUsername").value.trim(),
        password: $("registerPassword").value,
        nickname: nickname || null,
        inviteCode: invite || null
      });

      TaskApi.saveSession(data);
      TaskApi.clearAutoLoginSuppressed();
      // 不直接跳转：恢复码只出现这一次，先让用户抄下来
      showRecoveryCode(data.recoveryCode);
    } catch (err) {
      showAlert(registerAlert, registerAlertText, err.message || "注册失败，请稍后重试");
      setLoading(registerSubmit, false);
    }
  });

  /* ---------------- 恢复码弹窗 ---------------- */

  /**
   * 注册成功后展示恢复码
   *
   * 库里只有哈希，这里关掉就再也拿不到，所以按钮文案写成「我已保存」而不是「关闭」。
   * 复制失败不阻塞流程：用户还可以手抄。
   */
  function showRecoveryCode(code) {
    var modal = $("recoveryModal");
    var codeEl = $("recoveryCodeValue");
    if (!modal || !codeEl) {
      location.replace("app.html");
      return;
    }

    codeEl.textContent = code || "";
    modal.hidden = false;

    $("copyRecoveryBtn").addEventListener("click", function () {
      var value = codeEl.textContent;
      var done = function () {
        this.textContent = "已复制";
      };
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(value).then(done.bind(this), function () {});
      } else {
        var range = document.createRange();
        range.selectNodeContents(codeEl);
        var selection = window.getSelection();
        selection.removeAllRanges();
        selection.addRange(range);
        try {
          document.execCommand("copy");
          this.textContent = "已复制";
        } catch (e) {
          // 复制不了就让用户手选，不阻塞
        }
      }
    });

    $("recoveryDoneBtn").addEventListener("click", function () {
      location.replace("app.html");
    });
  }

  /* ---------------- 输入时清掉旧错误 ---------------- */

  [
    ["loginUsername", "loginUsernameField", "loginUsernameError"],
    ["loginPassword", "loginPasswordField", "loginPasswordError"],
    ["registerUsername", "registerUsernameField", "registerUsernameError"],
    ["registerNickname", "registerNicknameField", "registerNicknameError"],
    ["registerInvite", "registerInviteField", "registerInviteError"],
    ["registerPassword", "registerPasswordField", "registerPasswordError"],
    ["registerConfirm", "registerConfirmField", "registerConfirmError"]
  ].forEach(function (map) {
    var input = $(map[0]);
    if (!input) return;
    input.addEventListener("input", function () {
      setError(map[1], map[2], "");
      hideAlert(input.closest("form") === registerForm ? registerAlert : loginAlert);
    });
  });
})();
