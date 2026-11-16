/**
 * 任务工作台
 *
 * 数据流：TaskApi -> state -> render
 * 所有用户输入在拼进 innerHTML 前都经过 escapeHtml。
 */
(function () {
  "use strict";

  var PAGE_SIZE = 8;
  var STATUS_TODO = 0;
  var STATUS_DOING = 1;
  var STATUS_DONE = 2;

  var PRIORITY_LOW = 0;
  var PRIORITY_MEDIUM = 1;
  var PRIORITY_HIGH = 2;

  var state = {
    status: null,
    pageNum: 1,
    pageSize: PAGE_SIZE,
    total: 0,
    totalPages: 0,
    tasks: new Map(),
    me: TaskApi.getUser() || null,
    pendingDelete: null,
    editingPriority: null,
    // 编辑前这条任务是不是周期任务：用来判断"关掉重复"要不要发 clearRepeat
    editingRepeat: false,
    // 打开弹窗时库里的提醒值：用来判断"用户是清空了还是根本没动"
    remindOriginal: null,
    remindBeforeOriginal: null,
    notifyOpen: false,
    // 跨零点心跳：统计接口给的最早 nextResetAt，过期就全量重拉
    heartbeat: null,
    // 强制改密：弹窗不能关，改完才继续加载数据
    forcedPassword: false,
    // 首屏数据只加载一次（强制改密改完再补上）
    booted: false
  };

  var taskRequestId = 0;
  var lastFocused = null;

  var $ = function (id) {
    return document.getElementById(id);
  };

  var el = {
    todayLabel: $("todayLabel"),
    greeting: $("greeting"),
    greetingSub: $("greetingSub"),
    sidebarTip: $("sidebarTip"),

    statTodo: $("statTodo"),
    statDoing: $("statDoing"),
    statDone: $("statDone"),
    statRate: $("statRate"),
    statRing: $("statRing"),
    legendOneOff: $("legendOneOff"),
    legendRepeat: $("legendRepeat"),

    countAll: $("countAll"),
    countTodo: $("countTodo"),
    countDoing: $("countDoing"),
    countDone: $("countDone"),

    listTitle: $("listTitle"),
    listCount: $("listCount"),
    listSubtitle: $("listSubtitle"),
    taskList: $("taskList"),

    pagination: $("pagination"),
    pageInfo: $("pageInfo"),
    prevPage: $("prevPage"),
    nextPage: $("nextPage"),

    userMenu: $("userMenu"),
    userTrigger: $("userTrigger"),
    userDropdown: $("userDropdown"),
    userAvatar: $("userAvatar"),
    userNickname: $("userNickname"),
    userUsername: $("userUsername"),
    menuNickname: $("menuNickname"),
    menuUsername: $("menuUsername"),
    logoutBtn: $("logoutBtn"),
    refreshProfileBtn: $("refreshProfileBtn"),
    editProfileBtn: $("editProfileBtn"),
    adminPanelBtn: $("adminPanelBtn"),
    regenRecoveryBtn: $("regenRecoveryBtn"),

    recoveryCodeForm: $("recoveryCodeForm"),
    recoveryVerifyPassword: $("recoveryVerifyPassword"),
    recoveryVerifyField: $("recoveryVerifyField"),
    recoveryVerifyError: $("recoveryVerifyError"),
    recoveryCodeAlert: $("recoveryCodeAlert"),
    recoveryCodeAlertText: $("recoveryCodeAlertText"),
    recoveryResult: $("recoveryResult"),
    recoveryNewCode: $("recoveryNewCode"),
    recoveryCodeSubmit: $("recoveryCodeSubmit"),

    taskModal: $("taskModal"),
    taskModalTitle: $("taskModalTitle"),
    taskModalSubtitle: $("taskModalSubtitle"),
    taskForm: $("taskForm"),
    taskId: $("taskId"),
    taskTitle: $("taskTitle"),
    taskDesc: $("taskDesc"),
    descCount: $("descCount"),
    taskSubmit: $("taskSubmit"),
    taskAlert: $("taskAlert"),
    taskAlertText: $("taskAlertText"),
    taskPasswordField: $("taskPasswordField"),
    taskPassword: $("taskPassword"),
    taskPasswordError: $("taskPasswordError"),
    taskRepeatToggle: $("taskRepeatToggle"),
    taskRepeatBox: $("taskRepeatBox"),
    taskAnchor: $("taskAnchor"),
    taskInterval: $("taskInterval"),
    taskRepeatPreview: $("taskRepeatPreview"),
    taskIntervalQuick: $("taskIntervalQuick"),
    taskRemindField: $("taskRemindField"),
    taskRemindAt: $("taskRemindAt"),
    taskRemindClear: $("taskRemindClear"),
    taskRemindError: $("taskRemindError"),
    taskRemindBeforeField: $("taskRemindBeforeField"),
    taskRemindBefore: $("taskRemindBefore"),
    taskRemindBeforeError: $("taskRemindBeforeError"),

    notifyBtn: $("notifyBtn"),
    notifyBadge: $("notifyBadge"),
    notifyDrawer: $("notifyDrawer"),
    notifyBackdrop: $("notifyBackdrop"),
    notifyList: $("notifyList"),
    notifyReadAll: $("notifyReadAll"),
    notifyClose: $("notifyClose"),

    confirmModal: $("confirmModal"),
    confirmMessage: $("confirmMessage"),
    confirmDeleteBtn: $("confirmDeleteBtn"),
    deletePasswordField: $("deletePasswordField"),
    deletePassword: $("deletePassword"),
    deletePasswordError: $("deletePasswordError"),
    deleteAlert: $("deleteAlert"),
    deleteAlertText: $("deleteAlertText"),

    changePasswordBtn: $("changePasswordBtn"),
    deleteAccountBtn: $("deleteAccountBtn"),

    profileModal: $("profileModal"),
    profileForm: $("profileForm"),
    profileSubmit: $("profileSubmit"),
    profileNickname: $("profileNickname"),
    profileAvatarOptions: $("profileAvatarOptions"),
    profileAlert: $("profileAlert"),
    profileAlertText: $("profileAlertText"),

    passwordModal: $("passwordModal"),
    passwordForm: $("passwordForm"),
    passwordSubmit: $("passwordSubmit"),
    oldPassword: $("oldPassword"),
    newPassword: $("newPassword"),
    confirmPassword: $("confirmPassword"),
    passwordAlert: $("passwordAlert"),
    passwordAlertText: $("passwordAlertText"),

    accountModal: $("accountModal"),
    accountForm: $("accountForm"),
    accountSubmit: $("accountSubmit"),
    accountPassword: $("accountPassword"),
    accountUsername: $("accountUsername"),
    accountAlert: $("accountAlert"),
    accountAlertText: $("accountAlertText")
  };

  // 登录态判断挪到文件末尾的启动块：access token 只存在内存里，
  // 刚打开页面时得先用 refresh Cookie 换一张才知道有没有会话，那是异步的。

  /* ================= 渲染 ================= */

  /* ---------------- 预设头像 ---------------- */

  // 后端只认这 6 个标识，认不出的值会被拒；这里只负责把标识画成图
  var AVATAR_PRESETS = [
    { id: "whale-1", glyph: "🐋", name: "深海鲸" },
    { id: "whale-2", glyph: "🐳", name: "喷水鲸" },
    { id: "whale-3", glyph: "🐬", name: "海豚" },
    { id: "whale-4", glyph: "🐟", name: "小鱼" },
    { id: "whale-5", glyph: "🐡", name: "河豚" },
    { id: "whale-6", glyph: "🐙", name: "章鱼" }
  ];

  var NICKNAME_PATTERN = null;
  try {
    NICKNAME_PATTERN = new RegExp("^[\\p{IsHan}A-Za-z0-9_-]+$", "u");
  } catch (e) {
    // 老浏览器不认 Unicode 属性转义，退回只查长度的本地校验，服务端照样兜底
    NICKNAME_PATTERN = new RegExp("^\\S{2,20}$");
  }

  function avatarGlyph(id) {
    for (var i = 0; i < AVATAR_PRESETS.length; i++) {
      if (AVATAR_PRESETS[i].id === id) return AVATAR_PRESETS[i].glyph;
    }
    return "";
  }

  function nicknameInitial(nickname) {
    return Array.from(nickname || "")[0] || "·";
  }

  function renderUser(user) {
    if (!user) return;
    state.me = user;
    var nickname = user.nickname || user.username || "用户";
    var username = user.username || "";

    el.userNickname.textContent = nickname;
    el.userUsername.textContent = username;
    el.menuNickname.textContent = nickname;
    el.menuUsername.textContent = username;
    el.userAvatar.textContent = avatarGlyph(user.avatar) || nicknameInitial(nickname);
    document.title = nickname + " · TaskFlow";
    // 管理后台入口只在管理员身上出现；页面本身也会校验，这里只是别让人白点
    if (el.adminPanelBtn) {
      el.adminPanelBtn.hidden = Number(user.role) !== 1;
    }
    renderGreeting();
  }

  function renderGreeting() {
    var hour = new Date().getHours();
    var word = hour < 6 ? "夜深了" : hour < 11 ? "早上好" : hour < 14 ? "中午好" : hour < 18 ? "下午好" : "晚上好";
    var nickname = (state.me && (state.me.nickname || state.me.username)) || "";
    el.greeting.textContent = word + (nickname ? "，" + nickname : "");
  }

  function renderToday() {
    var now = new Date();
    var weekdays = ["日", "一", "二", "三", "四", "五", "六"];
    el.todayLabel.textContent =
      now.getFullYear() + " 年 " + (now.getMonth() + 1) + " 月 " + now.getDate() +
      " 日 · 星期" + weekdays[now.getDay()];
  }

  function priorityMeta(value) {
    var priority = Number(value);
    if (priority === 0) return { cls: "pill-low", label: "低优先级" };
    if (priority === 2) return { cls: "pill-high", label: "高优先级" };
    return { cls: "pill-medium", label: "中优先级" };
  }

  var CHECK_ICON =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><path d="m5 12 5 5L19 7"/></svg>';

  function formatShortDate(value) {
    if (!value) return "";
    var text = String(value);
    // 后端给的是 ISO 字符串：2026-11-02 或 2026-11-09T00:00:00
    return text.slice(5, 10);
  }

  function repeatMetaText(task) {
    var days = Number(task.repeatIntervalDays);
    var before = task.remindBeforeMinutes
      ? " · 提前 " + formatBefore(task.remindBeforeMinutes) + "提醒"
      : "";
    if (task.notStarted) {
      return "每 " + days + " 天 · " + formatShortDate(task.startsAt) + " 开始" + before;
    }
    return "每 " + days + " 天 · 自 " + formatShortDate(task.repeatAnchorDate) + " 起 · 下次重置 " +
      formatShortDate(task.nextResetAt) + " " + String(task.nextResetAt || "").slice(11, 16) + before;
  }

  function repeatBadge(task) {
    if (task.notStarted) return { cls: "pill-muted", label: "未开始" };
    if (task.completedThisPeriod) return { cls: "pill-ok", label: "本期已完成" };
    return { cls: "pill-info", label: "本期未完成" };
  }

  function taskRow(task) {
    var id = Number(task.id);
    var status = Number(task.status === null || task.status === undefined ? STATUS_TODO : task.status);
    // 循环任务没有终态：status 只存 0/1，"这一期做完了没"看 completedThisPeriod
    var isRepeat = task.repeatIntervalDays !== null && task.repeatIntervalDays !== undefined;
    var periodDone = isRepeat && !!task.completedThisPeriod;
    var title = TaskApi.escapeHtml(task.title || "未命名任务");
    var desc = task.description
      ? '<p class="task-desc">' + TaskApi.escapeHtml(task.description) + "</p>"
      : "";
    var priority = priorityMeta(task.priority);

    var toggleClass;
    var toggleLabel;
    var toggleAction;
    var toggleDisabled = "";
    var toggleContent = "";

    if (isRepeat) {
      if (task.notStarted) {
        // 还没到锚点：打卡按钮先别给，后端也会拒
        toggleClass = "st-todo";
        toggleLabel = "周期还没开始";
        toggleAction = "none";
        toggleDisabled = ' disabled aria-disabled="true"';
      } else if (periodDone) {
        toggleClass = "st-done";
        toggleLabel = "本期已完成";
        toggleAction = "none";
        toggleDisabled = ' disabled aria-disabled="true"';
        toggleContent = CHECK_ICON;
      } else {
        toggleClass = status === STATUS_DOING ? "st-doing" : "st-todo";
        toggleLabel = "本期完成";
        toggleAction = "complete";
      }
    } else {
      toggleClass = status === STATUS_DOING ? "st-doing" : status === STATUS_DONE ? "st-done" : "st-todo";
      toggleLabel = status === STATUS_TODO ? "开始任务" : status === STATUS_DOING ? "标记完成" : "已完成";
      toggleAction = status === STATUS_TODO ? "start" : status === STATUS_DOING ? "complete" : "none";
      toggleDisabled = status === STATUS_DONE ? ' disabled aria-disabled="true"' : "";
      toggleContent = status === STATUS_DONE ? CHECK_ICON : "";
    }

    var actions = "";
    if (isRepeat) {
      // 循环任务随时可以打卡，不用先"开始"；还没到锚点就只留编辑和删除
      if (task.notStarted) {
        actions += "";
      } else if (periodDone) {
        actions += '<button class="task-action" type="button" data-action="undo">撤销</button>';
      } else {
        actions += '<button class="task-action primary" type="button" data-action="complete">完成</button>';
      }
      if (!task.notStarted && status === STATUS_TODO) {
        actions += '<button class="task-action" type="button" data-action="start">开始</button>';
      }
    } else if (status === STATUS_TODO) {
      actions += '<button class="task-action primary" type="button" data-action="start">开始</button>';
    } else if (status === STATUS_DOING) {
      actions += '<button class="task-action primary" type="button" data-action="complete">完成</button>';
    } else if (status === STATUS_DONE) {
      actions += '<button class="task-action" type="button" data-action="undo-done">撤销完成</button>';
    }
    actions += '<button class="task-action" type="button" data-action="edit">编辑</button>';
    // 任何状态都能删。高优先级任务弹窗里会多要一次密码，
    // 低/中只要点一下确认——后端只看优先级，不看状态。
    actions += '<button class="task-action danger" type="button" data-action="delete">删除</button>';

    var badge = isRepeat ? repeatBadge(task) : null;

    return (
      '<article class="task-item' + (status === STATUS_DONE && !isRepeat ? " is-done" : "") + '" data-id="' + id + '">' +
        '<button class="status-toggle ' + toggleClass + '" type="button" data-action="' + toggleAction + '"' +
          toggleDisabled + ' title="' + toggleLabel + '" aria-label="' + toggleLabel + '">' +
          toggleContent +
        "</button>" +
        '<div class="task-main">' +
          '<div class="task-title-row">' +
            '<h3 class="task-title">' + title + "</h3>" +
            (badge ? '<span class="pill ' + badge.cls + '">' + badge.label + "</span>" : "") +
            '<span class="pill ' + priority.cls + '">' + priority.label + "</span>" +
          "</div>" +
          desc +
          '<div class="task-meta">' +
            "<span>#" + id + "</span>" +
            (isRepeat ? "<span>" + repeatMetaText(task) + "</span>" : "") +
            (task.remindAt
              ? "<span>提醒 " + formatShortDate(task.remindAt) + " " + String(task.remindAt).slice(11, 16) + "</span>"
              : "") +
            "<span>创建于 " + TaskApi.formatRelative(task.createTime) + "</span>" +
            (status === STATUS_DONE && !isRepeat && task.updateTime
              ? "<span>完成于 " + TaskApi.formatRelative(task.updateTime) + "</span>"
              : "") +
          "</div>" +
        "</div>" +
        '<div class="task-actions">' + actions + "</div>" +
      "</article>"
    );
  }

  var EMPTY_ICON =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2"/><rect x="9" y="3" width="6" height="4" rx="1"/><path d="M9 12h6"/><path d="M9 16h4"/></svg>';

  function emptyState() {
    var filtered = state.status !== null;
    return (
      '<div class="empty-state">' +
        '<div class="empty-art">' + EMPTY_ICON + "</div>" +
        "<h3>" + (filtered ? "这个视图还是空的" : "还没有任务") + "</h3>" +
        "<p>" + (filtered
          ? "换个筛选看看，或者把下一件要做的事记下来。"
          : "把脑子里悬着的那件事写下来，从第一条开始。") + "</p>" +
        '<button class="btn btn-primary" type="button" data-action="new">新建任务</button>' +
      "</div>"
    );
  }

  function errorState(message) {
    return (
      '<div class="empty-state">' +
        '<div class="empty-art" style="color:#d6404a;background:linear-gradient(160deg,#fdeef0,#fbe3e6)">' +
          '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 8v5"/><path d="M12 16h.01"/></svg>' +
        "</div>" +
        "<h3>列表加载失败</h3>" +
        "<p>" + TaskApi.escapeHtml(message || "请稍后重试") + "</p>" +
        '<button class="btn btn-ghost" type="button" data-action="retry">重新加载</button>' +
      "</div>"
    );
  }

  function renderSkeleton() {
    var row =
      '<div class="task-skeleton">' +
        '<div class="skeleton sk-circle"></div>' +
        '<div class="sk-lines">' +
          '<div class="skeleton sk-line w-40"></div>' +
          '<div class="skeleton sk-line w-75"></div>' +
        "</div>" +
      "</div>";
    el.taskList.innerHTML = Array.from({ length: 4 }, function () {
      return row;
    }).join("");
  }

  function renderTasks(tasks) {
    if (!tasks.length) {
      el.taskList.innerHTML = emptyState();
      return;
    }
    el.taskList.innerHTML = tasks.map(taskRow).join("");
  }

  function renderPagination(page) {
    el.pagination.hidden = !page.total;
    el.pageInfo.textContent = "共 " + page.total + " 条 · 第 " + page.pageNum + " / " + Math.max(page.totalPages, 1) + " 页";
    el.prevPage.disabled = page.pageNum <= 1;
    el.nextPage.disabled = page.pageNum >= page.totalPages;
  }

  function updateListHeading() {
    var title = "全部任务";
    var subtitle = "按创建时间倒序排列";
    if (state.status === STATUS_TODO) {
      title = "待办";
      subtitle = "还没开始的任务，挑一件先做";
    } else if (state.status === STATUS_DOING) {
      title = "进行中";
      subtitle = "正在推进的任务";
    } else if (state.status === STATUS_DONE) {
      title = "已完成";
      subtitle = "已经收尾的任务";
    }
    el.listTitle.textContent = title;
    el.listSubtitle.textContent = subtitle;
  }

  function updateSummary(stats) {
    var todo = Number(stats.todo) || 0;
    var doing = Number(stats.doing) || 0;
    var doneTotal = Number(stats.doneTotal) || 0;
    var oneOffDone = Number(stats.oneOffDone) || 0;
    var repeatDone = Number(stats.repeatDoneThisPeriod) || 0;
    var rate = Math.round((Number(stats.completionRate) || 0) * 100);
    var total = todo + doing + doneTotal;

    el.countAll.textContent = total;
    el.countTodo.textContent = todo;
    el.countDoing.textContent = doing;
    el.countDone.textContent = doneTotal;

    el.statTodo.textContent = todo;
    el.statDoing.textContent = doing;
    el.statDone.textContent = doneTotal;
    el.statRate.textContent = rate + "%";
    el.legendOneOff.textContent = oneOffDone;
    el.legendRepeat.textContent = repeatDone;

    // 扇形图只画「已完成」的构成：一次性 vs 循环本期
    if (doneTotal > 0) {
      var pct = Math.round((oneOffDone * 100) / doneTotal);
      el.statRing.style.background =
        "conic-gradient(var(--brand-600) 0 " + pct + "%, var(--success) " + pct + "% 100%)";
    } else {
      el.statRing.style.background = "#eef3f9";
    }

    var doneCard = document.querySelector(".stat-done");
    if (doneCard) {
      var tip = "一次性完成 " + oneOffDone + " 条 / 循环本期完成 " + repeatDone + " 条 / 完成率 " + rate + "%";
      doneCard.title = tip;
      doneCard.setAttribute("aria-label", "查看已完成任务：" + tip);
    }

    // 心跳过期时前端会全量重拉，这里只负责记下来
    state.heartbeat = stats.nextResetAt || null;

    if (total === 0) {
      el.greetingSub.textContent = "还没有任务，先写下第一件要做的事。";
      el.sidebarTip.textContent = "空白也是一种状态，写下一件小事就能开始。";
    } else if (todo === 0 && doing === 0) {
      el.greetingSub.textContent = "手头的任务都完成了，今天可以收工。";
      el.sidebarTip.textContent = "待办清空了，给自己留点空白。";
    } else {
      el.greetingSub.textContent = todo + " 个待办，" + doing + " 个进行中。一件一件来。";
      el.sidebarTip.textContent = todo > 0
        ? "还有 " + todo + " 件待办，先挑最重要的一件开始。"
        : doing + " 件正在推进，保持节奏。";
    }
  }

  /* ================= 数据加载 ================= */

  async function loadStats() {
    try {
      var stats = await TaskApi.tasks.statistics();
      updateSummary(stats || {});
      return true;
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "统计加载失败", "error");
      return false;
    }
  }

  async function loadTasks() {
    var requestId = ++taskRequestId;
    renderSkeleton();

    try {
      var page = await TaskApi.tasks.list({
        pageNum: state.pageNum,
        pageSize: state.pageSize,
        status: state.status
      });
      if (requestId !== taskRequestId) return true;

      state.total = page.total;
      state.totalPages = page.totalPages;
      state.tasks.clear();
      (page.list || []).forEach(function (task) {
        state.tasks.set(Number(task.id), task);
      });

      renderTasks(page.list || []);
      renderPagination(page);
      el.listCount.textContent = page.total;
      return true;
    } catch (err) {
      if (requestId !== taskRequestId) return false;
      if (err.status !== 401) {
        el.taskList.innerHTML = errorState(err.message);
        el.pagination.hidden = true;
        TaskApi.toast(err.message || "任务加载失败", "error");
      }
      return false;
    }
  }

  async function refreshAll(showToast) {
    var results = await Promise.all([loadTasks(), loadStats()]);
    if (showToast) {
      var ok = results[0] && results[1];
      TaskApi.toast(ok ? "数据已刷新" : "部分数据加载失败", ok ? "success" : "error");
    }
  }

  function applyFilter(status) {
    state.status = status;
    state.pageNum = 1;

    Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (btn) {
      var value = btn.dataset.status === "" ? null : Number(btn.dataset.status);
      btn.classList.toggle("is-active", value === status);
    });

    updateListHeading();
    loadTasks();
  }

  async function changeStatus(id, status, trigger) {
    if (trigger) trigger.disabled = true;
    try {
      await TaskApi.tasks.updateStatus(id, status);
      var doneMsg = status === STATUS_DOING ? "任务已开始"
        : status === STATUS_DONE ? "任务已完成" : "已撤销完成（原提醒不会恢复）";
      TaskApi.toast(doneMsg, "success");
      // 撤销后如果当前页被清空，退一页；只在“已完成”筛选下才会清空
      if (state.status === STATUS_DONE && state.tasks.size === 1 && state.pageNum > 1) {
        state.pageNum -= 1;
      }
      await Promise.all([loadTasks(), loadStats()]);
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "状态更新失败", "error");
      if (trigger) trigger.disabled = false;
    }
  }

  /**
   * 撤销循环任务的"本期完成"
   *
   * 后端按当前窗口删一条记录，0 行也算成功，所以这里不用先查有没有。
   */
  async function undoPeriod(id, trigger) {
    if (trigger) trigger.disabled = true;
    try {
      await TaskApi.tasks.undoCompletion(id);
      TaskApi.toast("已撤销本期完成", "success");
      if (state.status === STATUS_DONE && state.tasks.size === 1 && state.pageNum > 1) {
        state.pageNum -= 1;
      }
      await Promise.all([loadTasks(), loadStats()]);
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "撤销失败", "error");
      if (trigger) trigger.disabled = false;
    }
  }

  /* ================= 弹窗 ================= */

  function openModal(id) {
    var backdrop = $(id);
    if (!backdrop) return;
    lastFocused = document.activeElement;
    backdrop.classList.add("is-open");
    backdrop.setAttribute("aria-hidden", "false");
    document.body.style.overflow = "hidden";

    var first = backdrop.querySelector("input:not([type=hidden]), textarea, button");
    if (first) {
      window.setTimeout(function () {
        first.focus();
      }, 60);
    }
  }

  function closeModal(id) {
    var backdrop = $(id);
    if (!backdrop) return;
    // 强制改密期间不许关：改完密码才放行
    if (id === "passwordModal" && state.forcedPassword) return;
    backdrop.classList.remove("is-open");
    backdrop.setAttribute("aria-hidden", "true");
    document.body.style.overflow = "";

    if (id === "confirmModal") {
      state.pendingDelete = null;
      // 每次关掉都清干净，下次打开别看到上次的密码和报错
      el.deleteAlert.hidden = true;
      el.deletePassword.value = "";
      el.deletePasswordField.classList.remove("is-invalid");
      el.deletePasswordError.textContent = "";
    }
    if (id === "passwordModal") resetPasswordModal();
    if (id === "accountModal") resetAccountModal();
    if (id === "taskModal") {
      state.editingPriority = null;
      el.taskPassword.value = "";
      setTaskError("taskPasswordField", "taskPasswordError", "");
    }
    if (lastFocused && typeof lastFocused.focus === "function") {
      lastFocused.focus();
    }
  }

  function setTaskError(fieldId, errorId, message) {
    var field = $(fieldId);
    var error = $(errorId);
    field.classList.toggle("is-invalid", !!message);
    error.textContent = message || "";
    var input = field.querySelector("input, textarea");
    if (input) input.setAttribute("aria-invalid", message ? "true" : "false");
  }

  function updateDescCount() {
    el.descCount.textContent = el.taskDesc.value.length;
  }

  /**
   * 这次保存会不会把高优先级降下来
   * 只有「原优先级是高」且「新选的不是高」才算，新建任务永远不需要
   */
  function needsDowngradePassword() {
    var checked = document.querySelector('input[name="priority"]:checked');
    var next = checked ? Number(checked.value) : PRIORITY_MEDIUM;
    return state.editingPriority === PRIORITY_HIGH && next !== PRIORITY_HIGH;
  }

  function syncDowngradeField() {
    var show = needsDowngradePassword();
    el.taskPasswordField.hidden = !show;
    if (!show) {
      el.taskPassword.value = "";
      setTaskError("taskPasswordField", "taskPasswordError", "");
    }
  }

  /* ---------------- 周期任务（弹窗内） ---------------- */

  var previewTimer = null;
  var previewSeq = 0;

  function todayIso() {
    var now = new Date();
    var month = String(now.getMonth() + 1).padStart(2, "0");
    var day = String(now.getDate()).padStart(2, "0");
    return now.getFullYear() + "-" + month + "-" + day;
  }

  function repeatToggleOn() {
    return el.taskRepeatToggle.checked;
  }

  /** 后端给的是 2026-11-12T09:00:00，datetime-local 只认到分钟 */
  function toDatetimeLocal(value) {
    if (!value) return "";
    return String(value).slice(0, 16);
  }

  /**
   * 提前提醒的档位跟着区间收窄
   *
   * 每日任务选不了「提前 2 天」——提醒点会落进上一个窗口。
   * 前端先禁用，别让用户提交完才吃 10001。
   */
  function syncRemindBeforeOptions() {
    var days = Number(el.taskInterval.value) || 0;
    var maxMinutes = days * 24 * 60;
    Array.prototype.forEach.call(el.taskRemindBefore.options, function (opt) {
      if (!opt.value) return;
      opt.disabled = Number(opt.value) > maxMinutes;
    });
    var selected = el.taskRemindBefore.selectedOptions && el.taskRemindBefore.selectedOptions[0];
    if (selected && selected.disabled) {
      el.taskRemindBefore.value = "";
    }
  }

  /** 提前量的展示文案：≥48 小时说天，≥1 小时说小时，其余说分钟 */
  function formatBefore(minutes) {
    var m = Number(minutes);
    if (!m) return "";
    if (m >= 48 * 60) return (m / (24 * 60)) + " 天";
    if (m >= 60) return (m / 60) + " 小时";
    return m + " 分钟";
  }

  function syncRepeatBox() {
    var on = repeatToggleOn();
    el.taskRepeatBox.hidden = !on;
    // 提醒有两套模型：一次性用绝对时间，循环用「提前多少」
    el.taskRemindField.hidden = on;
    el.taskRemindBeforeField.hidden = !on;
    if (on) {
      el.taskRemindAt.value = "";
      setTaskError("taskRemindField", "taskRemindError", "");
    }
    syncRemindBeforeOptions();
    if (!on) {
      setTaskError("taskAnchorField", "taskAnchorError", "");
      setTaskError("taskIntervalField", "taskIntervalError", "");
      el.taskRepeatPreview.textContent = "改完日期和天数，这里会显示当前窗口。";
      return;
    }
    schedulePreview();
  }

  /**
   * 预览走服务端的试算接口，前端不本地算日期：
   * 时区、月末、跨年这些边界只在服务端维护一份。
   * 300ms 防抖，敲数字的时候别每下都发请求。
   */
  function schedulePreview() {
    if (previewTimer) window.clearTimeout(previewTimer);
    previewTimer = window.setTimeout(fetchPreview, 300);
  }

  async function fetchPreview() {
    var anchor = el.taskAnchor.value;
    var interval = Number(el.taskInterval.value);
    if (!anchor || !interval) {
      el.taskRepeatPreview.textContent = "填好起始日期和间隔天数就能看到当前窗口。";
      return;
    }
    var seq = ++previewSeq;
    try {
      var preview = await TaskApi.tasks.periodPreview(anchor, interval);
      // 连着改参数时只认最后一次的结果，早到的响应直接丢掉
      if (seq !== previewSeq) return;
      if (preview.notStarted) {
        el.taskRepeatPreview.textContent = "周期还没开始：" + String(preview.startsAt || "").slice(0, 10) + " 才开始第一期。";
      } else {
        el.taskRepeatPreview.textContent =
          "当前窗口 " + preview.periodStartDate + " 起 · 下次重置 " +
          String(preview.nextResetAt || "").slice(0, 10) + " " +
          String(preview.nextResetAt || "").slice(11, 16);
      }
      setTaskError("taskAnchorField", "taskAnchorError", "");
      setTaskError("taskIntervalField", "taskIntervalError", "");
    } catch (err) {
      if (seq !== previewSeq) return;
      el.taskRepeatPreview.textContent = err.message || "试算失败，检查一下日期和天数";
    }
  }

  function openTaskModal(task) {
    el.taskForm.reset();
    el.taskAlert.hidden = true;
    setTaskError("taskTitleField", "taskTitleError", "");
    setTaskError("taskDescField", "taskDescError", "");
    setTaskError("taskPasswordField", "taskPasswordError", "");
    el.taskPassword.value = "";

    if (task) {
      el.taskModalTitle.textContent = "编辑任务";
      el.taskModalSubtitle.textContent = "改完记得保存，任务状态不会在这里变化。";
      el.taskSubmit.textContent = "保存修改";
      el.taskId.value = task.id;
      el.taskTitle.value = task.title || "";
      el.taskDesc.value = task.description || "";
      var priority = Number(task.priority === null || task.priority === undefined ? 1 : task.priority);
      state.editingPriority = priority;
      var radio = document.querySelector('input[name="priority"][value="' + priority + '"]');
      if (radio) radio.checked = true;

      var isRepeat = task.repeatIntervalDays !== null && task.repeatIntervalDays !== undefined;
      state.editingRepeat = isRepeat;
      el.taskRepeatToggle.checked = isRepeat;
      el.taskAnchor.value = task.repeatAnchorDate || todayIso();
      el.taskInterval.value = isRepeat ? task.repeatIntervalDays : 7;

      state.remindOriginal = task.remindAt || null;
      state.remindBeforeOriginal = task.remindBeforeMinutes || null;
      el.taskRemindAt.value = toDatetimeLocal(task.remindAt);
      el.taskRemindBefore.value = task.remindBeforeMinutes ? String(task.remindBeforeMinutes) : "";
    } else {
      el.taskModalTitle.textContent = "新建任务";
      el.taskModalSubtitle.textContent = "写清楚要做什么，之后就不用再想。";
      el.taskSubmit.textContent = "创建任务";
      el.taskId.value = "";
      state.editingPriority = null;
      document.querySelector('input[name="priority"][value="1"]').checked = true;

      state.editingRepeat = false;
      el.taskRepeatToggle.checked = false;
      el.taskAnchor.value = todayIso();
      el.taskInterval.value = 7;

      state.remindOriginal = null;
      state.remindBeforeOriginal = null;
      el.taskRemindAt.value = "";
      el.taskRemindBefore.value = "";
    }

    setTaskError("taskRemindField", "taskRemindError", "");
    setTaskError("taskRemindBeforeField", "taskRemindBeforeError", "");

    syncRepeatBox();
    syncDowngradeField();
    updateDescCount();
    openModal("taskModal");
  }

  function openDeleteModal(task) {
    if (!task) return;
    state.pendingDelete = task;

    // 验密跟优先级走：高优先级才要密码，跟做没做完无关
    var needsPassword = Number(task.priority) === PRIORITY_HIGH;
    var title = task.title || "未命名任务";

    el.confirmMessage.textContent = needsPassword
      ? "「" + title + "」是高优先级任务，删掉就没有了。请输入登录密码确认。"
      : "确定删除「" + title + "」吗？删除后无法恢复。";

    // 密码框只在高优先级任务时露出来，低/中只做二次确认
    el.deletePasswordField.hidden = !needsPassword;
    el.deletePassword.value = "";
    el.deletePassword.setAttribute("aria-invalid", "false");
    el.deletePasswordError.textContent = "";
    el.deleteAlert.hidden = true;

    openModal("confirmModal");

    if (needsPassword) {
      window.setTimeout(function () {
        el.deletePassword.focus();
      }, 80);
    }
  }

  el.taskForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    el.taskAlert.hidden = true;

    var title = el.taskTitle.value.trim();
    var description = el.taskDesc.value.trim();
    var checked = document.querySelector('input[name="priority"]:checked');
    var priority = checked ? Number(checked.value) : 1;
    var id = el.taskId.value ? Number(el.taskId.value) : null;
    var valid = true;
    var downgrade = needsDowngradePassword();
    var password = downgrade ? el.taskPassword.value : null;

    if (!title) {
      setTaskError("taskTitleField", "taskTitleError", "请输入任务标题");
      valid = false;
    } else if (title.length > 100) {
      setTaskError("taskTitleField", "taskTitleError", "标题不能超过 100 个字符");
      valid = false;
    } else {
      setTaskError("taskTitleField", "taskTitleError", "");
    }

    if (description.length > 500) {
      setTaskError("taskDescField", "taskDescError", "描述不能超过 500 个字符");
      valid = false;
    } else {
      setTaskError("taskDescField", "taskDescError", "");
    }

    if (downgrade && !password) {
      setTaskError("taskPasswordField", "taskPasswordError", "请输入登录密码");
      valid = false;
    } else {
      setTaskError("taskPasswordField", "taskPasswordError", "");
    }

    // 周期参数：开了重复就必须有起始日期和合法天数，本地先挡一轮
    var repeatOn = repeatToggleOn();
    var anchor = el.taskAnchor.value;
    var interval = Number(el.taskInterval.value);
    if (repeatOn) {
      if (!anchor) {
        setTaskError("taskAnchorField", "taskAnchorError", "选一个起始日期");
        valid = false;
      } else {
        setTaskError("taskAnchorField", "taskAnchorError", "");
      }
      if (!interval || interval < 1 || interval > 365 || Math.floor(interval) !== interval) {
        setTaskError("taskIntervalField", "taskIntervalError", "间隔天数要在 1-365 之间");
        valid = false;
      } else {
        setTaskError("taskIntervalField", "taskIntervalError", "");
      }
    }

    // 提醒：一次性用绝对时间，循环用提前量。与旧值相同就不检查是否已过期，
    // 否则改个标题会被过期的回显值卡住（后端同一条规则）
    var remindInput = repeatOn ? "" : el.taskRemindAt.value;
    var remindIso = remindInput ? remindInput + ":00" : null;
    var remindBefore = repeatOn && el.taskRemindBefore.value
      ? Number(el.taskRemindBefore.value) : null;
    var remindUnchanged = !!state.remindOriginal && !!remindIso
      && toDatetimeLocal(state.remindOriginal) === remindInput;
    if (remindIso && !remindUnchanged && new Date(remindIso).getTime() <= Date.now()) {
      setTaskError("taskRemindField", "taskRemindError", "提醒时间要晚于当前时刻");
      valid = false;
    } else {
      setTaskError("taskRemindField", "taskRemindError", "");
    }

    if (!valid) return;

    var originalLabel = el.taskSubmit.textContent;    el.taskSubmit.disabled = true;
    el.taskSubmit.textContent = id ? "保存中…" : "创建中…";

    try {
      if (id) {
        var body = { title: title, description: description, priority: priority };
        if (downgrade) body.password = password;
        if (repeatOn) {
          body.repeatIntervalDays = interval;
          body.repeatAnchorDate = anchor;
        } else if (state.editingRepeat) {
          // 原来是周期任务、这次关掉了：后端靠 clearRepeat 才知道要清空周期两列
          body.clearRepeat = true;
        }
        if (!repeatOn) {
          if (remindIso) {
            body.remindAt = remindIso;
          } else if (state.remindOriginal) {
            // 原来有提醒、现在输入框空了：明确告诉后端要清掉
            body.clearRemindAt = true;
          }
        } else if (remindBefore) {
          body.remindBeforeMinutes = remindBefore;
        } else if (state.remindBeforeOriginal) {
          body.clearRemindBefore = true;
        }
        await TaskApi.tasks.update(id, body);
        TaskApi.toast("任务已更新", "success");
      } else {
        var createBody = { title: title, description: description, priority: priority };
        if (repeatOn) {
          createBody.repeatIntervalDays = interval;
          createBody.repeatAnchorDate = anchor;
        }
        if (remindIso) createBody.remindAt = remindIso;
        if (repeatOn && remindBefore) createBody.remindBeforeMinutes = remindBefore;
        await TaskApi.tasks.create(createBody);
        TaskApi.toast("任务已创建", "success");
      }
      closeModal("taskModal");
      if (!id) {
        // 新任务一定是待办：当前筛的是「进行中 / 已完成」就切回全部，
        // 否则留在原筛选，避免用户刚建完任务视角被莫名重置
        if (state.status !== null && state.status !== STATUS_TODO) {
          applyFilter(null);
          await loadStats();
          return;
        }
        state.pageNum = 1;
      }
      await refreshAll(false);
    } catch (err) {
      if (err.status !== 401) {
        el.taskAlertText.textContent = err.message || "保存失败，请稍后重试";
        el.taskAlert.hidden = false;
      }
    } finally {
      el.taskSubmit.disabled = false;
      el.taskSubmit.textContent = originalLabel;
    }
  });

  el.taskDesc.addEventListener("input", updateDescCount);

  // 重复开关：关掉就把参数区和提示一起收起来
  el.taskRepeatToggle.addEventListener("change", syncRepeatBox);

  // 清除提醒：只清输入框，提交时前端会据此发 clearRemindAt
  el.taskRemindClear.addEventListener("click", function () {
    el.taskRemindAt.value = "";
    setTaskError("taskRemindField", "taskRemindError", "");
  });
  el.taskAnchor.addEventListener("change", schedulePreview);
  el.taskInterval.addEventListener("input", schedulePreview);
  // 区间一变，提前提醒的可用档位也要跟着收窄
  el.taskInterval.addEventListener("input", syncRemindBeforeOptions);
  el.taskIntervalQuick.addEventListener("click", function (event) {
    var chip = event.target.closest("[data-interval]");
    if (!chip) return;
    el.taskInterval.value = chip.getAttribute("data-interval");
    syncRemindBeforeOptions();
    schedulePreview();
  });

  // 改优先级时顺手决定要不要露密码框（只有高降级才露）
  document.querySelectorAll('input[name="priority"]').forEach(function (radio) {
    radio.addEventListener("change", syncDowngradeField);
  });

  el.confirmDeleteBtn.addEventListener("click", async function () {
    var task = state.pendingDelete;
    if (!task) return;

    var needsPassword = Number(task.priority) === PRIORITY_HIGH;
    var password = needsPassword ? el.deletePassword.value : null;

    // 密码为空先在本地挡掉，省一次请求
    if (needsPassword && !password) {
      el.deletePasswordField.classList.add("is-invalid");
      el.deletePassword.setAttribute("aria-invalid", "true");
      el.deletePasswordError.textContent = "请输入登录密码";
      el.deletePassword.focus();
      return;
    }

    var originalLabel = el.confirmDeleteBtn.textContent;
    el.confirmDeleteBtn.disabled = true;
    el.confirmDeleteBtn.textContent = "删除中…";

    try {
      await TaskApi.tasks.remove(task.id, password);
      closeModal("confirmModal");
      TaskApi.toast("任务已删除", "success");

      if (state.tasks.size === 1 && state.pageNum > 1) {
        state.pageNum -= 1;
      }
      await refreshAll(false);
    } catch (err) {
      if (err.status === 401) return;
      // 密码错了就留在弹窗里让人重试，别关掉重来一遍
      el.deleteAlertText.textContent = err.message || "删除失败，请稍后重试";
      el.deleteAlert.hidden = false;
      if (needsPassword) {
        el.deletePassword.select();
        el.deletePassword.focus();
      }
    } finally {
      el.confirmDeleteBtn.disabled = false;
      el.confirmDeleteBtn.textContent = originalLabel;
    }
  });

  // 输入密码时清掉旧错误
  el.deletePassword.addEventListener("input", function () {
    el.deletePasswordField.classList.remove("is-invalid");
    el.deletePassword.setAttribute("aria-invalid", "false");
    el.deletePasswordError.textContent = "";
    el.deleteAlert.hidden = true;
  });

  // 密码框里按回车直接提交，不用再挪鼠标
  el.deletePassword.addEventListener("keydown", function (event) {
    if (event.key === "Enter") {
      event.preventDefault();
      el.confirmDeleteBtn.click();
    }
  });

  /* ---------- 修改密码 ---------- */

  function resetPasswordModal() {
    el.passwordForm.reset();
    el.passwordAlert.hidden = true;
    el.passwordAlertText.textContent = "";
    el.passwordSubmit.disabled = false;
    el.passwordSubmit.textContent = "保存新密码";
    setTaskError("oldPasswordField", "oldPasswordError", "");
    setTaskError("newPasswordField", "newPasswordError", "");
    setTaskError("confirmPasswordField", "confirmPasswordError", "");
  }

  function openPasswordModal(forced) {
    resetPasswordModal();
    state.forcedPassword = !!forced;
    // 强制改密时藏掉所有关闭入口（右上角 X 和取消按钮）：唯一出口是改完密码
    Array.prototype.forEach.call(
      el.passwordModal.querySelectorAll('[data-close="passwordModal"]'),
      function (btn) {
        btn.hidden = !!forced;
      }
    );
    openModal("passwordModal");
  }

  el.passwordForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    el.passwordAlert.hidden = true;

    var oldPwd = el.oldPassword.value;
    var newPwd = el.newPassword.value;
    var confirmPwd = el.confirmPassword.value;
    var valid = true;

    if (!oldPwd) {
      setTaskError("oldPasswordField", "oldPasswordError", "请输入当前密码");
      valid = false;
    } else {
      setTaskError("oldPasswordField", "oldPasswordError", "");
    }

    if (!newPwd) {
      setTaskError("newPasswordField", "newPasswordError", "请输入新密码");
      valid = false;
    } else if (newPwd.length < 8) {
      setTaskError("newPasswordField", "newPasswordError", "新密码至少 8 位");
      valid = false;
    } else if (!/[A-Za-z]/.test(newPwd) || !/[0-9]/.test(newPwd)) {
      setTaskError("newPasswordField", "newPasswordError", "新密码需同时包含字母和数字");
      valid = false;
    } else if (newPwd.length > 64) {
      setTaskError("newPasswordField", "newPasswordError", "新密码不能超过 64 位");
      valid = false;
    } else if (oldPwd && newPwd === oldPwd) {
      setTaskError("newPasswordField", "newPasswordError", "新密码不能和当前密码相同");
      valid = false;
    } else {
      setTaskError("newPasswordField", "newPasswordError", "");
    }

    if (!confirmPwd) {
      setTaskError("confirmPasswordField", "confirmPasswordError", "请再输入一遍新密码");
      valid = false;
    } else if (confirmPwd !== newPwd) {
      setTaskError("confirmPasswordField", "confirmPasswordError", "两次输入的密码不一致");
      valid = false;
    } else {
      setTaskError("confirmPasswordField", "confirmPasswordError", "");
    }

    if (!valid) return;

    el.passwordSubmit.disabled = true;
    el.passwordSubmit.textContent = "保存中…";

    try {
      // 后端会顺手把 token_version +1，并返回一张新 token：
      // 当前设备换上新票继续用，其他设备手里的旧票全部失效
      var data = await TaskApi.auth.changePassword({
        oldPassword: oldPwd,
        newPassword: newPwd
      });
      TaskApi.saveSession(data);
      state.me = TaskApi.getUser();
      renderUser(state.me);
      // 强制改密结束：先解锁再关，否则 closeModal 会把这次关闭吞掉
      state.forcedPassword = false;
      closeModal("passwordModal");
      TaskApi.toast("密码已更新，其他设备的登录已失效", "success");
      // 被强制改密的用户首屏数据一直没加载，这里补上
      bootData();
    } catch (err) {
      if (err.status !== 401) {
        el.passwordAlertText.textContent = err.message || "修改密码失败，请稍后重试";
        el.passwordAlert.hidden = false;
      }
    } finally {
      el.passwordSubmit.disabled = false;
      el.passwordSubmit.textContent = "保存新密码";
    }
  });

  [el.oldPassword, el.newPassword, el.confirmPassword].forEach(function (input) {
    input.addEventListener("input", function () {
      el.passwordAlert.hidden = true;
      setTaskError(input.id + "Field", input.id + "Error", "");
    });
  });

  /* ---------- 注销账号 ---------- */

  function resetAccountModal() {
    el.accountForm.reset();
    el.accountAlert.hidden = true;
    el.accountAlertText.textContent = "";
    el.accountSubmit.disabled = false;
    el.accountSubmit.textContent = "永久注销";
    setTaskError("accountPasswordField", "accountPasswordError", "");
    setTaskError("accountUsernameField", "accountUsernameError", "");
  }

  function openAccountModal() {
    resetAccountModal();
    openModal("accountModal");
  }

  el.accountForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    el.accountAlert.hidden = true;

    var password = el.accountPassword.value;
    var username = el.accountUsername.value.trim();
    var valid = true;

    if (!password) {
      setTaskError("accountPasswordField", "accountPasswordError", "请输入登录密码");
      valid = false;
    } else {
      setTaskError("accountPasswordField", "accountPasswordError", "");
    }

    if (!username) {
      setTaskError("accountUsernameField", "accountUsernameError", "请输入用户名以确认");
      valid = false;
    } else {
      setTaskError("accountUsernameField", "accountUsernameError", "");
    }

    if (!valid) return;

    el.accountSubmit.disabled = true;
    el.accountSubmit.textContent = "注销中…";

    try {
      // 用户名对不对交给后端比：前端拦住了的话，这条防误删逻辑就等于没测过
      await TaskApi.auth.deleteAccount({ password: password, username: username });
      closeModal("accountModal");
      // 账号已经没了：本页清干净，并让其他标签一起回登录页
      TaskApi.signOut("账号已注销");
      TaskApi.goLogin("账号已注销");
    } catch (err) {
      if (err.status !== 401) {
        el.accountAlertText.textContent = err.message || "注销失败，请稍后重试";
        el.accountAlert.hidden = false;
      }
    } finally {
      el.accountSubmit.disabled = false;
      el.accountSubmit.textContent = "永久注销";
    }
  });

  [el.accountPassword, el.accountUsername].forEach(function (input) {
    input.addEventListener("input", function () {
      el.accountAlert.hidden = true;
      setTaskError(input.id + "Field", input.id + "Error", "");
    });
  });

  /* ================= 事件绑定 ================= */

  el.taskList.addEventListener("click", function (event) {
    var trigger = event.target.closest("[data-action]");
    if (!trigger || !el.taskList.contains(trigger)) return;

    var action = trigger.dataset.action;
    if (action === "new") {
      openTaskModal(null);
      return;
    }
    if (action === "retry") {
      loadTasks();
      loadStats();
      return;
    }

    var item = trigger.closest(".task-item");
    if (!item) return;
    var id = Number(item.dataset.id);
    var task = state.tasks.get(id);

    if (action === "edit") {
      openTaskModal(task);
    } else if (action === "delete") {
      openDeleteModal(task);
    } else if (action === "start") {
      changeStatus(id, STATUS_DOING, trigger);
    } else if (action === "complete") {
      changeStatus(id, STATUS_DONE, trigger);
    } else if (action === "undo") {
      undoPeriod(id, trigger);
    } else if (action === "undo-done") {
      changeStatus(id, STATUS_TODO, trigger);
    }
  });

  Array.prototype.forEach.call(document.querySelectorAll(".nav-item"), function (btn) {
    btn.addEventListener("click", function () {
      applyFilter(btn.dataset.status === "" ? null : Number(btn.dataset.status));
    });
  });

  el.prevPage.addEventListener("click", function () {
    if (state.pageNum > 1) {
      state.pageNum -= 1;
      loadTasks();
    }
  });

  el.nextPage.addEventListener("click", function () {
    if (state.pageNum < state.totalPages) {
      state.pageNum += 1;
      loadTasks();
    }
  });

  ["refreshBtn"].forEach(function (id) {
    var btn = $(id);
    if (!btn) return;
    btn.addEventListener("click", function () {
      refreshAll(true);
    });
  });

  // 统计卡也能当筛选入口：点「待办」就跳到待办，跟左侧导航同一套逻辑
  Array.prototype.forEach.call(document.querySelectorAll("[data-stat-status]"), function (card) {
    function activate() {
      applyFilter(Number(card.getAttribute("data-stat-status")));
    }
    card.addEventListener("click", activate);
    card.addEventListener("keydown", function (event) {
      if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        activate();
      }
    });
  });

  $("newTaskBtn").addEventListener("click", function () {
    openTaskModal(null);
  });

  // 弹窗关闭：右上角 ×、取消按钮、点遮罩
  Array.prototype.forEach.call(document.querySelectorAll("[data-close]"), function (btn) {
    btn.addEventListener("click", function () {
      closeModal(btn.dataset.close);
    });
  });

  Array.prototype.forEach.call(document.querySelectorAll(".modal-backdrop"), function (backdrop) {
    backdrop.addEventListener("click", function (event) {
      if (event.target === backdrop) closeModal(backdrop.id);
    });
  });

  /* ---------- 编辑资料 ---------- */

  // 当前选中的头像：预设标识，或 "none"（用昵称首字）
  var pickedAvatar = "none";

  function buildAvatarOptions() {
    var html = AVATAR_PRESETS.map(function (preset) {
      return (
        '<button class="avatar-option" type="button" role="radio" aria-checked="false"' +
        ' data-avatar="' + preset.id + '" title="' + preset.name + '">' + preset.glyph + "</button>"
      );
    }).join("");
    html +=
      '<button class="avatar-option avatar-option-text" type="button" role="radio" aria-checked="false"' +
      ' data-avatar="none" title="用昵称首字">字</button>';
    el.profileAvatarOptions.innerHTML = html;
  }

  function selectAvatar(id) {
    pickedAvatar = id;
    Array.prototype.forEach.call(
      el.profileAvatarOptions.querySelectorAll(".avatar-option"),
      function (btn) {
        var on = btn.getAttribute("data-avatar") === id;
        btn.classList.toggle("is-selected", on);
        btn.setAttribute("aria-checked", on ? "true" : "false");
      }
    );
    // 「首字」那格直接显示昵称的第一个字，省得猜
    var noneBtn = el.profileAvatarOptions.querySelector('[data-avatar="none"]');
    if (noneBtn) noneBtn.textContent = nicknameInitial(el.profileNickname.value.trim());
  }

  function openProfileModal() {
    var me = state.me || {};
    el.profileForm.reset();
    el.profileAlert.hidden = true;
    el.profileAlertText.textContent = "";
    setTaskError("profileNicknameField", "profileNicknameError", "");
    el.profileSubmit.disabled = false;
    el.profileSubmit.textContent = "保存资料";
    el.profileNickname.value = me.nickname || me.username || "";
    selectAvatar(me.avatar || "none");
    openModal("profileModal");
  }

  el.profileAvatarOptions.addEventListener("click", function (event) {
    var btn = event.target.closest(".avatar-option");
    if (!btn) return;
    selectAvatar(btn.getAttribute("data-avatar"));
  });

  // 昵称还在打字时，「首字」那格跟着变
  el.profileNickname.addEventListener("input", function () {
    if (pickedAvatar === "none") selectAvatar("none");
  });

  el.profileForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    el.profileAlert.hidden = true;

    var me = state.me || {};
    var nickname = el.profileNickname.value.trim();
    var codePoints = Array.from(nickname).length;
    var valid = true;

    if (!nickname) {
      setTaskError("profileNicknameField", "profileNicknameError", "请输入昵称");
      valid = false;
    } else if (codePoints < 2 || codePoints > 20) {
      setTaskError("profileNicknameField", "profileNicknameError", "昵称要在 2-20 个字之间");
      valid = false;
    } else if (!NICKNAME_PATTERN.test(nickname)) {
      setTaskError("profileNicknameField", "profileNicknameError", "只能用汉字、字母、数字、下划线或短横线");
      valid = false;
    } else {
      setTaskError("profileNicknameField", "profileNicknameError", "");
    }

    if (!valid) return;

    // 只把真的变了的字段发出去：后端把"没传"当成"不改"
    var body = {};
    if (nickname !== (me.nickname || "")) body.nickname = nickname;
    if (pickedAvatar === "none") {
      if (me.avatar) body.clearAvatar = true;
    } else if (pickedAvatar !== me.avatar) {
      body.avatar = pickedAvatar;
    }

    if (!Object.keys(body).length) {
      el.profileAlert.hidden = false;
      el.profileAlertText.textContent = "没有改动，直接关掉就行";
      return;
    }

    el.profileSubmit.disabled = true;
    el.profileSubmit.textContent = "保存中…";
    try {
      var profile = await TaskApi.auth.updateProfile(body);
      renderUser(TaskApi.updateUser(profile));
      closeModal("profileModal");
      TaskApi.toast("资料已更新", "success");
    } catch (err) {
      el.profileAlert.hidden = false;
      el.profileAlertText.textContent = err.message || "保存失败，请稍后再试";
    } finally {
      el.profileSubmit.disabled = false;
      el.profileSubmit.textContent = "保存资料";
    }
  });

  /* ---------- 站内提醒 ---------- */

  function setNotifyDrawer(open) {
    state.notifyOpen = open;
    el.notifyDrawer.classList.toggle("is-open", open);
    el.notifyDrawer.setAttribute("aria-hidden", String(!open));
    el.notifyBackdrop.hidden = !open;
    if (open) loadNotifications();
  }

  async function refreshUnread() {
    try {
      var data = await TaskApi.notifications.unreadCount();
      var count = data && data.count ? Number(data.count) : 0;
      el.notifyBadge.hidden = count <= 0;
      el.notifyBadge.textContent = count > 99 ? "99+" : String(count);
    } catch (err) {
      // 401 由 api.js 统一处理，其他错误不该打扰用户
    }
  }

  async function loadNotifications() {
    el.notifyList.innerHTML = '<p class="notify-empty">加载中…</p>';
    try {
      var page = await TaskApi.notifications.list({ pageNum: 1, pageSize: 20 });
      renderNotifications(page.list || []);
    } catch (err) {
      el.notifyList.innerHTML = '<p class="notify-empty">' +
        TaskApi.escapeHtml(err.message || "加载失败，请稍后再试") + "</p>";
    }
  }

  function renderNotifications(list) {
    if (!list.length) {
      el.notifyList.innerHTML =
        '<p class="notify-empty">还没有提醒。给一次性任务设个时间，到点会在这里出现。</p>';
      return;
    }
    el.notifyList.innerHTML = list.map(function (n) {
      var taskId = n.taskId === null || n.taskId === undefined ? "" : Number(n.taskId);
      return (
        '<button class="notify-item' + (n.readAt ? "" : " is-unread") + '" type="button"' +
        ' data-id="' + Number(n.id) + '" data-task="' + taskId + '">' +
        '<span class="notify-title">' + TaskApi.escapeHtml(n.title || "提醒") + "</span>" +
        '<span class="notify-content">' + TaskApi.escapeHtml(n.content || "") + "</span>" +
        "<time>" + TaskApi.formatRelative(n.createdAt) + "</time>" +
        "</button>"
      );
    }).join("");
  }

  el.notifyBtn.addEventListener("click", function () {
    setNotifyDrawer(!state.notifyOpen);
  });

  el.notifyClose.addEventListener("click", function () {
    setNotifyDrawer(false);
  });

  el.notifyBackdrop.addEventListener("click", function () {
    setNotifyDrawer(false);
  });

  el.notifyReadAll.addEventListener("click", async function () {
    try {
      await TaskApi.notifications.markAllRead();
      await loadNotifications();
      await refreshUnread();
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "操作失败", "error");
    }
  });

  el.notifyList.addEventListener("click", async function (event) {
    var item = event.target.closest(".notify-item");
    if (!item) return;

    var id = Number(item.getAttribute("data-id"));
    var taskId = item.getAttribute("data-task");
    item.classList.remove("is-unread");
    try {
      await TaskApi.notifications.markRead(id);
      refreshUnread();
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "标记已读失败", "error");
    }

    if (!taskId) return;
    // 点击一律降级成打开编辑弹窗：任务可能不在当前页、也不满足当前筛选，
    // 去"高亮某一页的卡片"是自找麻烦
    try {
      var task = await TaskApi.tasks.get(taskId);
      setNotifyDrawer(false);
      openTaskModal(task);
    } catch (err) {
      if (err.status !== 401) TaskApi.toast("任务已删除", "info");
    }
  });

  /* ---------- 用户菜单 ---------- */

  function setMenu(open) {
    el.userMenu.classList.toggle("is-open", open);
    el.userTrigger.setAttribute("aria-expanded", String(open));
    Array.prototype.forEach.call(el.userDropdown.querySelectorAll(".menu-item"), function (item) {
      item.tabIndex = open ? 0 : -1;
    });
  }

  el.userTrigger.addEventListener("click", function () {
    setMenu(!el.userMenu.classList.contains("is-open"));
  });

  el.userTrigger.addEventListener("keydown", function (event) {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      setMenu(true);
      var first = el.userDropdown.querySelector(".menu-item");
      if (first) first.focus();
    }
  });

  document.addEventListener("click", function (event) {
    if (!el.userMenu.contains(event.target)) setMenu(false);
  });

  el.editProfileBtn.addEventListener("click", function () {
    setMenu(false);
    openProfileModal();
  });

  el.refreshProfileBtn.addEventListener("click", async function () {
    setMenu(false);
    try {
      var profile = await TaskApi.auth.me();
      TaskApi.updateUser(profile);
      renderUser(profile);
      TaskApi.toast("账号信息已刷新", "success");
    } catch (err) {
      if (err.status !== 401) TaskApi.toast(err.message || "账号信息刷新失败", "error");
    }
  });

  el.changePasswordBtn.addEventListener("click", function () {
    setMenu(false);
    openPasswordModal();
  });

  el.deleteAccountBtn.addEventListener("click", function () {
    setMenu(false);
    openAccountModal();
  });

  el.adminPanelBtn.addEventListener("click", function () {
    setMenu(false);
    location.href = "admin.html";
  });

  /* ---------- 重新生成恢复码 ---------- */

  function openRecoveryCodeModal() {
    el.recoveryCodeForm.reset();
    el.recoveryVerifyField.classList.remove("is-invalid");
    el.recoveryVerifyError.textContent = "";
    el.recoveryCodeAlert.hidden = true;
    el.recoveryResult.hidden = true;
    el.recoveryNewCode.textContent = "";
    el.recoveryCodeSubmit.textContent = "生成新码";
    el.recoveryCodeSubmit.disabled = false;
    openModal("recoveryCodeModal");
  }

  el.regenRecoveryBtn.addEventListener("click", function () {
    setMenu(false);
    openRecoveryCodeModal();
  });

  el.recoveryCodeForm.addEventListener("submit", async function (event) {
    event.preventDefault();
    el.recoveryCodeAlert.hidden = true;

    var password = el.recoveryVerifyPassword.value;
    if (!password) {
      el.recoveryVerifyField.classList.add("is-invalid");
      el.recoveryVerifyError.textContent = "请输入当前密码";
      return;
    }
    el.recoveryVerifyField.classList.remove("is-invalid");
    el.recoveryVerifyError.textContent = "";

    el.recoveryCodeSubmit.disabled = true;
    el.recoveryCodeSubmit.textContent = "生成中…";
    try {
      var data = await TaskApi.auth.regenerateRecoveryCode({ password: password });
      el.recoveryNewCode.textContent = data.recoveryCode;
      el.recoveryResult.hidden = false;
      el.recoveryVerifyPassword.value = "";
      el.recoveryCodeSubmit.textContent = "再生成一张";
      TaskApi.toast("新恢复码已生成，旧码已作废", "success");
    } catch (err) {
      if (err.status !== 401) {
        el.recoveryCodeAlertText.textContent = err.message || "生成失败，请稍后再试";
        el.recoveryCodeAlert.hidden = false;
      }
    } finally {
      el.recoveryCodeSubmit.disabled = false;
    }
  });

  el.logoutBtn.addEventListener("click", async function () {
    setMenu(false);
    el.logoutBtn.disabled = true;
    var serverCleared = true;
    try {
      // 服务端把 jti 写进 Redis 黑名单、作废 refresh 链表，并清掉 Cookie
      await TaskApi.auth.logout();
    } catch (err) {
      // 401 说明服务端已经认为这张票无效，等价于退出成功；
      // 其余（断网、网关 5xx）说明撤销请求没落地，Cookie 还在
      serverCleared = !!err && err.status === 401;
    } finally {
      el.logoutBtn.disabled = false;
    }

    if (serverCleared) {
      TaskApi.signOut("已退出登录");
      TaskApi.goLogin("已退出登录");
      return;
    }

    // 请求没落地：Cookie 还在，登录页一探测就会把人弹回工作台，
    // 那就成了"看着退出了、其实没退"。本设备先清干净，再压住自动进站，
    // 让用户至少能停在登录页确认状态或换个账号登录。
    TaskApi.clearSession();
    TaskApi.suppressAutoLogin();
    TaskApi.goLogin("退出请求没有送达，本设备已清理；服务端会话可能仍然有效，请稍后重试");
  });

  document.addEventListener("keydown", function (event) {
    if (event.key !== "Escape") return;
    if (state.notifyOpen) {
      setNotifyDrawer(false);
    } else if (el.taskModal.classList.contains("is-open")) {
      closeModal("taskModal");
    } else if (el.confirmModal.classList.contains("is-open")) {
      closeModal("confirmModal");
    } else if (el.passwordModal.classList.contains("is-open")) {
      closeModal("passwordModal");
    } else if (el.accountModal.classList.contains("is-open")) {
      closeModal("accountModal");
    } else if (el.userMenu.classList.contains("is-open")) {
      setMenu(false);
      el.userTrigger.focus();
    }
  });

  // 新建任务弹窗里 Ctrl/Cmd + Enter 直接提交
  el.taskForm.addEventListener("keydown", function (event) {
    if ((event.ctrlKey || event.metaKey) && event.key === "Enter") {
      event.preventDefault();
      if (typeof el.taskForm.requestSubmit === "function") {
        el.taskForm.requestSubmit();
      }
    }
  });

  /* ================= 启动 ================= */

  function startApp() {
    buildAvatarOptions();
    renderToday();
    if (state.me) renderUser(state.me);

    TaskApi.auth
      .me()
      .then(function (profile) {
        var merged = TaskApi.updateUser(profile);
        state.me = merged;
        renderUser(merged);

        if (merged.mustChangePassword) {
          // 管理员重置过密码：先改密码再说。这时候不拉列表、不轮询，
          // 否则首屏就是一片 403/30018 的报错
          openPasswordModal(true);
          return;
        }
        bootData();
      })
      .catch(function (err) {
        if (err && err.status === 401) return;
        // 拿不到资料也别把页面卡死，该报的错让具体接口自己报
        bootData();
      });
  }

  function bootData() {
    if (state.booted) return;
    state.booted = true;

    updateListHeading();
    refreshAll(false);

    // 未读数轮询：页面可见时 20 秒一次，切到后台就停，切回来立刻补一次。
    // 浏览器对后台标签页的定时器会节流到一分钟以上，固定 setInterval 会让人以为提醒没到。
    document.addEventListener("visibilitychange", function () {
      if (document.visibilityState === "visible") {
        startNotifyPolling();
      } else {
        stopNotifyPolling();
      }
    });

    startNotifyPolling();

    // 跨零点：统计接口给的心跳过了就全量重拉。
    // 分桶后「已完成」桶里的任务在待办视图里没有卡片可盯，只能靠这个聚合值。
    window.setInterval(function () {
      if (state.heartbeat && new Date(state.heartbeat).getTime() <= Date.now()) {
        state.heartbeat = null;
        refreshAll(false);
      }
    }, 60 * 1000);
  }

  var notifyTimer = null;

  function startNotifyPolling() {
    stopNotifyPolling();
    if (document.visibilityState !== "visible") return;
    refreshUnread();
    notifyTimer = window.setInterval(refreshUnread, 20 * 1000);
  }

  function stopNotifyPolling() {
    if (notifyTimer) {
      window.clearInterval(notifyTimer);
      notifyTimer = null;
    }
  }

  // access token 只在内存里：刚打开页面时先拿 refresh Cookie 换一张，
  // 换得到才载入数据，换不到才回登录页。
  TaskApi.ensureSession().then(function (ok) {
    if (ok) {
      startApp();
      return;
    }
    // 断网不是"会话失效"：跳登录页只会让人以为被踢下线。
    // 页面既然已经加载出来，说明刚才还通，让用户恢复网络后刷新即可。
    if (!navigator.onLine) {
      TaskApi.toast("网络已断开，恢复后刷新页面即可", "error");
      return;
    }
    TaskApi.goLogin("登录已失效，请重新登录");
  });
})();
