// S3b 上限组合：重型用户 perf_2（五万条），pageNum=500&pageSize=100，OFFSET 49900
// 这是接口允许的最坏组合，只记录不设硬目标

import { login, call } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 10),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
  },
};

export function setup() {
  const { token } = login(__ENV.USER || 'perf_2');
  if (!token) throw new Error('S3b setup 登录失败');
  return { token };
}

export default function (data) {
  call('GET', '/tasks?pageNum=500&pageSize=100', null, data.token);
}
