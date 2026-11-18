// 公共工具：统一请求、业务码判定、自定义指标
// 关键点：业务失败和限流都是 HTTP 200，必须解析 body 的 code 才算数

import http from 'k6/http';
import { Trend, Rate, Counter } from 'k6/metrics';

export const BASE = __ENV.BASE || 'http://localhost:8080/api';
export const PASSWORD = __ENV.PASSWORD || 'admin123';

export const bizFail = new Rate('biz_fail');
export const okLatency = new Trend('ok_latency', true);
export const failLatency = new Trend('fail_latency', true);
export const slowRequests = new Counter('slow_requests');

export function login(username) {
  const res = http.post(`${BASE}/auth/login`, JSON.stringify({ username, password: PASSWORD }), {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'POST /auth/login' },
  });
  let token = null;
  try { token = JSON.parse(res.body).data.token; } catch (e) { /* 失败时 token 保持 null */ }
  return { token, status: res.status, body: res.body };
}

export function call(method, path, body, token, extraTags) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = `Bearer ${token}`;

  const tags = Object.assign({ name: path.split('?')[0] }, extraTags || {});
  const res = http.request(method, `${BASE}${path}`, body ? JSON.stringify(body) : null, { headers, tags });

  let code = -1;
  try { code = JSON.parse(res.body).code; } catch (e) { /* 非 JSON 响应按 -1 处理 */ }

  const ok = res.status === 200 && code === 0;
  bizFail.add(ok ? 0 : 1);
  if (ok) okLatency.add(res.timings.duration);
  else failLatency.add(res.timings.duration);
  if (res.timings.duration > 1000) slowRequests.add(1);

  return { res, code, ok };
}

// 每个 VU 固定一个账号，避免同账号并发登录踩 refresh 家族
export function pickUser(prefix, from, to) {
  const span = to - from + 1;
  return `${prefix}_${from + (__VU % span)}`;
}
