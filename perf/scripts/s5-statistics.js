// S5 统计：重型用户 perf_3（两万条，其中 2000 条循环）
// 要验证的是 computeBuckets 把所有循环任务拉进内存再分桶，不是多次 count

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
    'http_req_duration{name:/tasks/statistics}': ['p(95)<500'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_3');
  if (!token) throw new Error('S5 setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks/statistics', null, data.token);
}
