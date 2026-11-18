// S3b 拆分之一：只测深 OFFSET，页大小保持 10
// 和 S3 的区别是用户为 perf_2（五万条），OFFSET 仍是 4990；对比 S3 看数据量影响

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
  if (!token) throw new Error('S3b-deep setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks?pageNum=500&pageSize=10', null, data.token);
}
