/**
 * 找回密码页
 *
 * 走的是匿名接口 /auth/recovery/reset：只要用户名 + 恢复码 + 新密码。
 * 失败一律显示服务端那句「用户名或恢复码无效」，前端不做细分——
 * 细分就等于告诉别人「这个用户名存在，只是码错了」。
 */
(function () {
  "use strict";

  var $ = function (id) {
    return document.getElementById(id);
  };

  var form = $("recoveryForm");
  var alertBox = $("recoveryAlert");
  var alertText = $("recoveryAlertText");
  var submit = $("recoverySubmit");

  function setError(fieldId, errorId, message) {
    var field = $(fieldId);
    var error = $(errorId);
    if (!field || !error) return;
    field.classList.toggle("is-invalid", !!message);
    error.textContent = message || "";
  }

  function setLoading(loading) {
    var label = submit.querySelector(".btn-label");
    if (!label) return;
    if (loading) {
      submit.dataset.originalLabel = label.textContent;
      label.textContent = "提交中…";
      submit.disabled = true;
    } else {
      if (submit.dataset.originalLabel) label.textContent = submit.dataset.originalLabel;
      submit.disabled = false;
    }
  }

  function validate() {
    var ok = true;
    var username = $("recoveryUsername").value.trim();
    var code = $("recoveryCode").value.trim();
    var password = $("recoveryPassword").value;
    var confirm = $("recoveryConfirm").value;

    if (!username) {
      setError("recoveryUsernameField", "recoveryUsernameError", "请输入用户名");
      ok = false;
    } else {
      setError("recoveryUsernameField", "recoveryUsernameError", "");
    }

    if (!code) {
      setError("recoveryCodeField", "recoveryCodeError", "请输入恢复码");
      ok = false;
    } else {
      setError("recoveryCodeField", "recoveryCodeError", "");
    }

    if (!password) {
      setError("recoveryPasswordField", "recoveryPasswordError", "请输入新密码");
      ok = false;
    } else if (password.length < 8 || password.length > 64) {
      setError("recoveryPasswordField", "recoveryPasswordError", "密码长度需在 8-64 位之间");
      ok = false;
    } else if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
      setError("recoveryPasswordField", "recoveryPasswordError", "密码需同时包含字母和数字");
      ok = false;
    } else {
      setError("recoveryPasswordField", "recoveryPasswordError", "");
    }

    if (confirm !== password) {
      setError("recoveryConfirmField", "recoveryConfirmError", "两次输入的密码不一致");
      ok = false;
    } else {
      setError("recoveryConfirmField", "recoveryConfirmError", "");
    }

    return ok;
  }

  Array.prototype.forEach.call(document.querySelectorAll(".password-toggle"), function (btn) {
    btn.addEventListener("click", function () {
      var input = $(btn.dataset.target);
      if (!input) return;
      var show = input.type === "password";
      input.type = show ? "text" : "password";
      btn.textContent = show ? "隐藏" : "显示";
    });
  });

  [
    ["recoveryUsername", "recoveryUsernameField", "recoveryUsernameError"],
    ["recoveryCode", "recoveryCodeField", "recoveryCodeError"],
    ["recoveryPassword", "recoveryPasswordField", "recoveryPasswordError"],
    ["recoveryConfirm", "recoveryConfirmField", "recoveryConfirmError"]
  ].forEach(function (map) {
    var input = $(map[0]);
    if (!input) return;
    input.addEventListener("input", function () {
      setError(map[1], map[2], "");
      alertBox.hidden = true;
    });
  });

  form.addEventListener("submit", async function (event) {
    event.preventDefault();
    alertBox.hidden = true;
    if (!validate()) return;

    setLoading(true);
    try {
      await TaskApi.auth.resetWithRecovery({
        username: $("recoveryUsername").value.trim(),
        recoveryCode: $("recoveryCode").value.trim(),
        newPassword: $("recoveryPassword").value
      });

      alertBox.classList.remove("alert-error");
      alertBox.classList.add("alert-success");
      alertText.textContent = "密码已重置，正在返回登录页…";
      alertBox.hidden = false;
      window.setTimeout(function () {
        location.replace("index.html");
      }, 1200);
    } catch (err) {
      alertText.textContent = err.message || "重置失败，请稍后再试";
      alertBox.hidden = false;
      setLoading(false);
    }
  });
})();
