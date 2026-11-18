// S1 登录：只压成功路径
// 限流只统计失败，成功路径不进计数，所以不用清 Redis；每个 VU 固定一个账号避免互相踩

import { login, bizFail } from './lib.js';

const FROM = Number(__ENV.FROM || 4);
const TO = Number(__ENV.TO || 503);

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
  },
};

export default function () {
  const span = TO - FROM + 1;
  const username = `perf_${FROM + (__VU % span)}`;
  const { token, status } = login(username);
  bizFail.add(token ? 0 : 1);
  if (!token) {
    // 登录失败时把状态码打出来，方便区分是限流、密码错还是服务端 500
    console.error(`login failed: user=${username} status=${status}`);
  }
}
