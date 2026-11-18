// S0 认证底噪：只打 /auth/me，测 Redis 黑名单 + 两次 sys_user 主键查询的固定成本
// 注意：/auth/me 在 filter 里查一次库，controller 的 getProfile 又查一次，共两次

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 10),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_1');
  if (!token) throw new Error('S0 setup 登录失败，检查账号与口令');
  return { token };
}

export default function (data) {
  call('GET', '/auth/me', null, data.token);
}
