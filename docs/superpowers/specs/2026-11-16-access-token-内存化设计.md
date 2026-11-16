# access token 移出 localStorage

> 2026-11-16。范围只限前端会话层，后端接口与 Cookie 策略一行没动。
> 起因：2026-11-15 安全复盘把「access token 存在 localStorage」列为待办第 ② 条。

## 1. 问题

token 在 `localStorage`，等于把凭证写在磁盘上等 XSS 来拿：

- 只要页面上有一个注入点（第三方脚本、某个 `innerHTML` 没转义、供应链投毒），
  攻击者拿到 token 之后**不受页面生命周期限制**：可以慢慢用，甚至配合
  refresh Cookie 续命 7 天。
- CSP 已经收得很紧（`script-src 'self'`，没有内联脚本），但 CSP 只是降低概率，
  不是消除：它拦不住「自己在自己的代码里拼接了外部内容」这类问题。

真正的目标不是「让 XSS 发不出请求」（同源下做不到），而是**别让 XSS 拿走能长期复用的凭证**。

## 2. 方案

| 项 | 改前 | 改后 |
| --- | --- | --- |
| access token | `localStorage["taskflow.token"]` | 模块内存变量 `session.token` |
| 页面刷新 | 从 localStorage 读回来 | 用 refresh Cookie 换一张新的 |
| 用户展示信息 | localStorage | 仍然 localStorage（token/nickname/avatar，不是凭证） |
| 多标签 | 天然共享 localStorage | `BroadcastChannel` 在内存间同步 |

关键函数（`static/js/api.js`）：

- `ensureSession()`：内存里有未过期的 token 就直接 true，没有就 refresh，失败返回 false。
  **失败不跳转**——登录页要用它判断「其实已经登录了」，工作台要用它判断「该回登录页」，
  两边动作相反，跳转交给调用方。
- `request()`：`auth` 请求在 `!token || needsRefresh()` 时先刷新再发，
  合并了「刚打开页面」和「快过期」两种要刷新的情况。
- `signOut()`：本页清空 + 广播 logout；`clearSession()` 只清本页、不广播。
  区别在于 401 兜底时不能替别的标签做决定。

## 3. 为什么还要跨标签同步

这是改完才暴露出来的新风险，不处理比不改更糟：

refresh 票是**轮换**的，一张只能换一次，旧的再用就算重放。token 放在 localStorage 时，
多个标签共享同一张，谁先刷新都行；改成内存后每个标签各记各的，30 分钟后可能两个标签
在几秒内先后刷新——第二个拿着已经被用掉的旧票，命中重放检测，`revokeByFamily` 把整条链
作废，**两个标签一起掉线**。

`RefreshTokenServiceImpl` 原本有 5 秒并发宽限（同一张旧票在窗口内返回同一张新票），
能吸收「同一时刻」的并发，但吸收不了「一个标签在后台睡了五分钟才醒」。所以用
`BroadcastChannel` 把新 token 同步过去：通道只在内存/进程间传递，不落盘，
不破坏「token 不进存储」这条。

代价：Safari 15.4 之前没有 `BroadcastChannel`，那类浏览器退化成每个标签独立刷新，
多标签场景下有掉线风险。这个项目不打算支持那么老的浏览器。

## 4. 拿到的和没拿到的

拿到的：

- XSS 即使成功，也只能在当前页面生命周期内用这张 token；页面一关、一刷新就没了，
  攻击者手上没有能长期复用的东西。
- 刷新页面/重新打开浏览器靠 refresh Cookie 自动恢复，用户无感。

没拿到的：

- 同源 XSS 仍然能在页面里发请求（这是同源的固有性质，不是这个方案能解决的）。
- 如果攻击者能拿到 refresh Cookie（HttpOnly 一般拿不到，但服务端泄露不算），一样等于丢号。
- 每次整页导航都会多一次 `/auth/refresh` 请求（登录后跳转、刷新页面各一次）。
  换来的是凭证不落盘，值。

## 5. 验证（2026-11-16 浏览器实测）

1. 登录后 `localStorage` 只有 `taskflow.user`，没有 `taskflow.token`
2. 刷新页面 → 自动恢复会话，数据完整（16 条任务）
3. 未登录直接开 `app.html` → 回登录页
4. 已登录开 `index.html` → 自动进工作台
5. 标签 A 登录 → 停在登录页的标签 B 自动跳工作台
6. 标签 A 退出 → 两个标签都回登录页，`localStorage` 清空，登录页提示「已退出登录」
7. 塞一张坏 token 再请求 → 401 → 自动 refresh → 重放成功（兜底逻辑没被破坏）
8. `mvn clean test` 228/228 全绿（后端无改动，确认没被前端行为带跑偏）

## 6. 以后要动这里的话

- 别把 token 加回 localStorage「为了少一次请求」。少一次请求，多一个长期风险。
- `ensureSession()` 失败时不要自己 `location.replace`，交给调用方：登录页和工作台
  对失败的反应正好相反。
- 加了新的刷新入口（比如新页面自己调 refresh），记得走 `refreshSession()` 的单飞，
  不要直接 fetch `/auth/refresh`，并发轮换会撞重放检测。
