// S3b 拆分之二：只测大页，页码回到第一页
// 和 S3b-deep 对比，看 342ms 里有多少是 100 条结果集本身的开销

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 10),
  duration: __ENV.DURATION || '15s',
  thresholds: {
    biz_fail: ['rate==0'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_2');
  if (!token) throw new Error('S3c setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks?pageNum=1&pageSize=100', null, data.token);
}
