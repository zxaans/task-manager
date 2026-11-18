// S2 列表首页：重型用户 perf_1，两万条，零循环任务
// 一次请求实际跑四条 SQL：selectRepeatTasks、countOneOffByStatus、COUNT(*)、主查询

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 30),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
    'http_req_duration{name:/tasks}': ['p(95)<200'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_1');
  if (!token) throw new Error('S2 setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks?pageNum=1&pageSize=10', null, data.token);
}
