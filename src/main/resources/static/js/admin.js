/**
 * 管理后台
 *
 * 只做展示和调用，权限判断全在服务端：这个页面即使被普通用户打开，
 * 接口也会回 403；前端那层 role 检查只是别让人白看一个空壳。
 */
(function () {
  "use strict";

  var PAGE_SIZE = 10;

  var state = {
    pageNum: 1,
    totalPages: 0,
    keyword: "",
    status: ""
  };

  var $ = function (id) {
    return document.getElementById(id);
  };

  var el = {
    me: $("adminMe"),
    searchInput: $("searchInput"),
    statusFilter: $("statusFilter"),
    searchBtn: $("searchBtn"),
    rows: $("userRows"),
    empty: $("emptyHint"),
    prev: $("prevPage"),
    next: $("nextPage"),
    pageInfo: $("pageInfo"),
    modal: $("secretModal"),
    modalTitle: $("secretTitle"),
    modalHint: $("secretHint"),
    modalValue: $("secretValue"),
    copyBtn: $("copySecretBtn"),
    closeBtn: $("closeSecretBtn")
  };

  function esc(value) {
    return TaskApi.escapeHtml(value);
  }

  /* ---------------- 列表 ---------------- */

  async function loadUsers() {
    el.rows.innerHTML = '<tr><td colspan="8" class="admin-cell-empty">加载中…</td></tr>';
    try {
      var query = { pageNum: state.pageNum, pageSize: PAGE_SIZE };
      if (state.keyword) query.keyword = state.keyword;
      if (state.status !== "") query.status = state.status;

      var page = await TaskApi.admin.list(query);
      renderRows(page.list || []);
      state.totalPages = page.totalPages || 0;

      var total = page.total || 0;
      el.pageInfo.textContent = "第 " + (page.pageNum || 1) + " / " + Math.max(1, state.totalPages)
        + " 页 · 共 " + total + " 人";
      el.prev.disabled = !page.hasPrev;
      el.next.disabled = !page.hasNext;
      el.empty.hidden = (page.list || []).length > 0;
    } catch (err) {
      el.rows.innerHTML = "";
      el.empty.hidden = false;
      el.empty.textContent = err.message || "加载失败，请稍后再试";
      el.pageInfo.textContent = "—";
      el.prev.disabled = true;
      el.next.disabled = true;
    }
  }

  function renderRows(users) {
    if (!users.length) {
      el.rows.innerHTML = "";
      return;
    }
    el.rows.innerHTML = users.map(function (user) {
      var isAdmin = Number(user.role) === 1;
      var enabled = Number(user.status) === 1;
      var mustChange = Number(user.mustChangePassword) === 1;

      return (
        "<tr>" +
        '<td class="admin-cell-id">' + Number(user.id) + "</td>" +
        "<td><strong>" + esc(user.username) + "</strong></td>" +
        "<td>" + esc(user.nickname || "—") + "</td>" +
        '<td><span class="admin-tag' + (isAdmin ? " is-admin" : "") + '">'
          + (isAdmin ? "管理员" : "普通") + "</span></td>" +
        '<td><span class="admin-tag' + (enabled ? " is-on" : " is-off") + '">'
          + (enabled ? "启用" : "禁用") + "</span>"
          + (mustChange ? '<span class="admin-tag is-warn">待改密</span>' : "") + "</td>" +
        '<td class="admin-cell-num">' + Number(user.taskCount || 0) + "</td>" +
        "<td>" + esc(TaskApi.formatDateTime(user.createTime)) + "</td>" +
        '<td class="admin-cell-actions">' +
        '<button class="admin-btn admin-btn-sm" data-action="reset-password" data-id="'
          + Number(user.id) + '" data-name="' + esc(user.username) + '">重置密码</button>' +
        '<button class="admin-btn admin-btn-sm" data-action="reset-code" data-id="'
          + Number(user.id) + '" data-name="' + esc(user.username) + '">重置恢复码</button>' +
        '<button class="admin-btn admin-btn-sm" data-action="toggle-status" data-id="'
          + Number(user.id) + '" data-next="' + (enabled ? 0 : 1) + '">'
          + (enabled ? "禁用" : "启用") + "</button>" +
        "</td>" +
        "</tr>"
      );
    }).join("");
  }

  /* ---------------- 一次性凭证弹窗 ---------------- */

  function showSecret(title, hint, value) {
    el.modalTitle.textContent = title;
    el.modalHint.textContent = hint;
    el.modalValue.textContent = value;
    el.modal.hidden = false;
    el.copyBtn.textContent = "复制";
  }

  el.closeBtn.addEventListener("click", function () {
    el.modal.hidden = true;
  });

  el.copyBtn.addEventListener("click", function () {
    var value = el.modalValue.textContent;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(value).then(function () {
        el.copyBtn.textContent = "已复制";
      }, function () {});
    } else {
      var range = document.createRange();
      range.selectNodeContents(el.modalValue);
      var selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      try {
        document.execCommand("copy");
        el.copyBtn.textContent = "已复制";
      } catch (e) {
        // 复制不了就手抄
      }
    }
  });

  /* ---------------- 操作 ---------------- */

  el.rows.addEventListener("click", async function (event) {
    var btn = event.target.closest("button[data-action]");
    if (!btn) return;

    var action = btn.getAttribute("data-action");
    var id = btn.getAttribute("data-id");
    var name = btn.getAttribute("data-name");
    btn.disabled = true;

    try {
      if (action === "reset-password") {
        if (!window.confirm("确定重置 " + name + " 的密码？对方所有设备会立刻下线，"
            + "下次登录必须先改密码。")) {
          return;
        }
        var pwd = await TaskApi.admin.resetPassword(id);
        showSecret("临时密码 · " + pwd.username,
          "把这串密码告诉对方。只显示这一次，关掉就没了；对方登录后必须先改成自己的密码。",
          pwd.tempPassword);
      } else if (action === "reset-code") {
        if (!window.confirm("确定重置 " + name + " 的恢复码？旧码会立刻作废。")) {
          return;
        }
        var code = await TaskApi.admin.resetRecoveryCode(id);
        showSecret("新恢复码 · " + code.username,
          "交给对方自己保存。只显示这一次，关掉就没了。",
          code.recoveryCode);
      } else if (action === "toggle-status") {
        var next = Number(btn.getAttribute("data-next"));
        var verb = next === 1 ? "启用" : "禁用";
        if (!window.confirm("确定" + verb + "账号 " + name + "？")) {
          return;
        }
        await TaskApi.admin.updateStatus(id, next);
        TaskApi.toast("已" + verb, "success");
        await loadUsers();
      }
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "操作失败", "error");
    } finally {
      btn.disabled = false;
    }
  });

  /* ---------------- 筛选与分页 ---------------- */

  function search(resetPage) {
    state.keyword = el.searchInput.value.trim();
    state.status = el.statusFilter.value;
    if (resetPage) state.pageNum = 1;
    loadUsers();
  }

  el.searchBtn.addEventListener("click", function () {
    search(true);
  });

  el.searchInput.addEventListener("keydown", function (event) {
    if (event.key === "Enter") {
      event.preventDefault();
      search(true);
    }
  });

  el.statusFilter.addEventListener("change", function () {
    search(true);
  });

  el.prev.addEventListener("click", function () {
    if (state.pageNum > 1) {
      state.pageNum -= 1;
      loadUsers();
    }
  });

  el.next.addEventListener("click", function () {
    if (state.pageNum < state.totalPages) {
      state.pageNum += 1;
      loadUsers();
    }
  });

  /* ---------------- 启动 ---------------- */

  TaskApi.ensureSession().then(async function (ok) {
    if (!ok) {
      TaskApi.goLogin("登录已失效，请重新登录");
      return;
    }

    try {
      var me = await TaskApi.auth.me();
      TaskApi.updateUser(me);
      if (Number(me.role) !== 1) {
        location.replace("app.html");
        return;
      }
      el.me.textContent = me.nickname || me.username;
      loadUsers();
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "加载失败", "error");
    }
  });
})();
