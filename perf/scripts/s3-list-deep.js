// S3 列表深页：同样的重user，OFFSET 4990
// 判据是 S3 的 P95 减 S2 的 P95（差值为 OFFSET 成本），不是绝对值

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
    'http_req_duration{name:/tasks}': ['p(95)<500'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_1');
  if (!token) throw new Error('S3 setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks?pageNum=500&pageSize=10', null, data.token);
}
