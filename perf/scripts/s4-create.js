// S4 创建任务：写路径，看连接池和事务开销
// 注意：每轮会真插数据，跑完要重置数据集（perf/data/seed.sql）

import { login, call, pickUser } from './lib.js';

export const options = {
  vus: Number(__ENV.VUS || 20),
  duration: __ENV.DURATION || '60s',
  thresholds: {
    biz_fail: ['rate==0'],
    'http_req_duration{name:/tasks}': ['p(95)<300'],
  },
};

export function setup() {
  // 每个 VU 一个账号，统一在这里取 token：VU 编号在 setup 里拿不到，
  // 所以预登一批（默认 30 个），默认函数按 __VU 取模
  const tokens = [];
  for (let i = 0; i < 30; i++) {
    const { token } = login(`perf_${4 + i}`);
    if (token) tokens.push(token);
  }
  if (tokens.length === 0) throw new Error('S4 setup 一个 token 都没拿到');
  return { tokens };
}

export default function (data) {
  const token = data.tokens[__VU % data.tokens.length];
  call('POST', '/tasks', {
    title: `压测任务 ${__VU}-${__ITER}`,
    description: 'perf seed',
    priority: __ITER % 3,
  }, token);
}
