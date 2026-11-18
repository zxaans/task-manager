// S6 混合：列表:创建:统计 = 7:2:1
// 用来验证单场景结论在混合负载下是否还成立

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 40),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
    http_req_failed: ['rate==0'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_1');
  if (!token) throw new Error('S6 setup 登录失败');
  return { token };
}

export default function (data) {
  const r = Math.random();
  if (r < 0.7) {
    call('GET', '/tasks?pageNum=1&pageSize=10', null, data.token);
  } else if (r < 0.9) {
    call('POST', '/tasks', {
      title: `混合压测 ${__VU}-${__ITER}`,
      description: 'perf mixed',
      priority: __ITER % 3,
    }, data.token);
  } else {
    call('GET', '/tasks/statistics', null, data.token);
  }
}
