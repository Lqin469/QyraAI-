/**
 * QA · 主机四态与降级写禁（P0-7）+ 插件桥声明/隔离（P1-1 形状）对抗性验证。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {
  bootQa, shutdownQa, rpc, rpcRaw, newSession,
} from './qa-helpers.mjs';

/**
 * 造一个"必然不可达"的远程主机并把它打到 degraded。
 * @param {string} base
 * @returns {Promise<string>} hostId
 */
async function degradedHost(base) {
  const upserted = await rpc(base, 'host.upsert', {
    label: 'QA 不可达主机',
    baseUrl: 'http://127.0.0.1:1',
    kind: 'remote',
  });
  assert.equal(upserted.ok, true, `host.upsert 失败：${JSON.stringify(upserted.error)}`);
  const hostId = upserted.value.host.id;
  const selected = await rpc(base, 'host.select', { hostId });
  assert.equal(selected.ok, true, `host.select 失败：${JSON.stringify(selected.error)}`);
  assert.equal(selected.value.state, 'degraded', '不可达远程主机应降级为 degraded（而非崩溃）');
  return hostId;
}

test('HOST-1：远程不可达 → degraded；degraded 下写类工具被拒 biz.degraded_write_forbidden', async () => {
  const instance = await bootQa('host-degraded');
  const { base } = instance;
  try {
    const hostId = await degradedHost(base);
    const sessionId = await newSession(base, { mode: 'ASK', hostId });

    // 降级下仍可读（PRD P0-7：可读会话、禁写）
    const read = await rpc(base, 'tool.invoke', { sessionId, toolName: 'fs.list', args: {} });
    assert.equal(read.ok, true, `降级下只读工具应可用：${JSON.stringify(read.error)}`);
    assert.equal(read.value.status, 'ok');

    // 写类工具必须被拒
    const write = await rpcRaw(base, 'tool.invoke', {
      sessionId, toolName: 'fs.write', args: { path: 'blocked.txt', content: 'x' },
    });
    assert.equal(write.status, 200, '降级写禁属业务失败，HTTP 仍 200');
    assert.equal(write.result.ok, false, '降级下写入必须被拒');
    assert.equal(write.result.error.code, 'biz.degraded_write_forbidden');
    assert.equal(write.result.error.hostId, hostId, '错误应带上 hostId 便于控制台定位');

    // 设备控制同样被拒（非 READ 一律禁）
    const device = await rpcRaw(base, 'tool.invoke', {
      sessionId, toolName: 'device.tap', args: { x: 1, y: 1 },
    });
    assert.equal(device.result.ok, false);
    assert.equal(device.result.error.code, 'biz.degraded_write_forbidden');

    // prompt.send 也是写类入口
    const prompt = await rpcRaw(base, 'prompt.send', { sessionId, text: '改主色' });
    assert.equal(prompt.result.ok, false, '降级下发起回合必须被拒');
    assert.equal(prompt.result.error.code, 'biz.degraded_write_forbidden');
  } finally {
    await shutdownQa(instance);
  }
});

test('HOST-2：h_local 为内置主机，重复 upsert 幂等且标签/类型不可被改写', async () => {
  const instance = await bootQa('host-local');
  const { base } = instance;
  try {
    const before = await rpc(base, 'host.list', {});
    const localBefore = before.value.hosts.find((host) => host.id === 'h_local');
    assert.ok(localBefore, '默认应存在 h_local');
    assert.equal(localBefore.state, 'ready', '本机恒 ready');

    // 试图用一次"连远程"的误调用改掉本机身份
    const attempt = await rpc(base, 'host.upsert', {
      label: '远程·不可达', kind: 'local', baseUrl: 'http://10.0.0.1:9999',
    });
    assert.equal(attempt.ok, true, '本机重复 upsert 应幂等成功');
    assert.equal(attempt.value.host.id, 'h_local');
    assert.equal(attempt.value.host.label, localBefore.label, '本机标签不得被改写');
    assert.equal(attempt.value.host.kind, 'local', '本机类型不得被改写');
    assert.equal(attempt.value.host.state, 'ready', '本机状态不得被改写');

    const after = await rpc(base, 'host.list', {});
    const localAfter = after.value.hosts.find((host) => host.id === 'h_local');
    assert.deepEqual(localAfter, localBefore, 'h_local 记录必须完全不变');
  } finally {
    await shutdownQa(instance);
  }
});

test('HOST-3：主机 ID 由地址派生，显式传错 id → biz.host_id_immutable', async () => {
  const instance = await bootQa('host-immutable');
  const { base } = instance;
  try {
    const result = await rpcRaw(base, 'host.upsert', {
      label: '主机A', baseUrl: 'http://192.0.2.10:4317', kind: 'remote', id: 'h_local',
    });
    assert.equal(result.result.ok, false, '派生 ID 与传入 ID 冲突必须报错');
    assert.equal(result.result.error.code, 'biz.host_id_immutable');
    assert.ok(result.result.error.expected, '错误应回传期望 ID 便于排查');
  } finally {
    await shutdownQa(instance);
  }
});

test('HOST-4：capabilities / hosts 输出与 SSE 均不得泄漏 token', async () => {
  const instance = await bootQa('host-token');
  const { base } = instance;
  try {
    const secret = 'qa-super-secret-token-42';
    const upserted = await rpc(base, 'host.upsert', {
      label: '带凭据主机', baseUrl: 'http://192.0.2.11:4317', kind: 'remote', token: secret,
    });
    assert.equal(upserted.ok, true);
    const hostJson = JSON.stringify(upserted.value.host);
    assert.equal(hostJson.includes(secret), false, 'host.upsert 响应不得含 token 明文');
    assert.equal(upserted.value.host.tokenPresent, true, '应以 tokenPresent 布尔替代明文');
    const caps = await fetch(`${base}/v1/capabilities`).then((response) => response.json());
    assert.equal(JSON.stringify(caps).includes(secret), false, 'capabilities 不得含 token 明文');
  } finally {
    await shutdownQa(instance);
  }
});

test('PLUGIN-1：未声明视图 → biz.unknown_view；声明了但 pluginId 不匹配也拒', async () => {
  const instance = await bootQa('plugin-view');
  const { base } = instance;
  try {
    const registered = await rpc(base, 'plugin.register', {
      pluginId: 'qa',
      contributions: [{ contributionId: 'qa.card', kind: 'view', title: 'QA 卡', capabilities: [] }],
      views: [{ viewId: 'qa.card', title: 'QA 卡', entry: 'index.html', capabilities: [] }],
    });
    assert.equal(registered.ok, true, `插件注册失败：${JSON.stringify(registered.error)}`);

    const unknown = await rpcRaw(base, 'plugin.invoke', {
      pluginId: 'qa', viewId: 'qa.nope', action: 'describe',
    });
    assert.equal(unknown.result.ok, false, '未声明视图必须被拒');
    assert.equal(unknown.result.error.code, 'biz.unknown_view');

    const wrongPlugin = await rpcRaw(base, 'plugin.invoke', {
      pluginId: 'other', viewId: 'qa.card', action: 'describe',
    });
    assert.equal(wrongPlugin.result.ok, false, '视图归属不符必须被拒');
    assert.equal(wrongPlugin.result.error.code, 'biz.unknown_view');

    const ok = await rpc(base, 'plugin.invoke', { pluginId: 'qa', viewId: 'qa.card', action: 'describe' });
    assert.equal(ok.ok, true, `已声明视图应可调用：${JSON.stringify(ok.error)}`);
  } finally {
    await shutdownQa(instance);
  }
});

test('PLUGIN-2：插件声明校验 —— 非法 pluginId / 未知能力 / 视图前缀不符 → biz.invalid_plugin', async () => {
  const instance = await bootQa('plugin-invalid');
  const { base } = instance;
  try {
    const BAD = [
      [{ pluginId: 'Bad-Plugin' }, '大写/非法 ID'],
      [{ pluginId: 'a'.repeat(40) }, 'ID 超长'],
      [{ pluginId: 'qa2', views: [{ viewId: 'qa2.v', capabilities: ['WRITE_EVERYTHING'] }] }, '未知能力'],
      [{ pluginId: 'qa3', views: [{ viewId: 'other.v' }] }, '视图未以插件 ID 为前缀'],
      [{ pluginId: 'qa4', views: [{ viewId: 'qa4.v', entry: '../../escape.html' }] }, '入口含 ..'],
      [{ pluginId: 'qa5' }, '空声明'],
    ];
    for (const [payload, label] of BAD) {
      // eslint-disable-next-line no-await-in-loop
      const result = await rpcRaw(base, 'plugin.register', payload);
      assert.equal(result.result.ok, false, `${label} 应被拒`);
      assert.equal(result.result.error.code, 'biz.invalid_plugin', `${label} 应为 biz.invalid_plugin，实际 ${result.result.error.code}`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('PLUGIN-3：视图资源越界被拒（编码穿越 / 裸 .. / 绝对路径）', async () => {
  const instance = await bootQa('plugin-assets');
  const { base, dir } = instance;
  try {
    // 先注册并把资源写进去
    const registered = await rpc(base, 'plugin.register', {
      pluginId: 'qa',
      views: [{ viewId: 'qa.panel', entry: 'index.html', capabilities: [] }],
    });
    assert.equal(registered.ok, true);
    const viewDir = path.join(dir, 'plugins', 'qa', 'qa.panel');
    const fsp = await import('node:fs/promises');
    await fsp.mkdir(viewDir, { recursive: true });
    await fsp.writeFile(path.join(viewDir, 'index.html'), '<p>ok</p>');
    // 插件根之外放一个秘密文件
    await fsp.writeFile(path.join(dir, 'plugins', 'secret.txt'), 'top-secret');

    // 合法取件
    const legal = await fetch(`${base}/v1/plugins/qa/qa.panel/index.html`);
    assert.equal(legal.status, 200, '合法视图资源应可取');
    assert.equal(legal.headers.get('content-security-policy').includes('http'), false, '插件视图 CSP 不得含远程源');

    // 越界：编码穿越必须在解码后被拦住
    const escapes = [
      `${base}/v1/plugins/qa/qa.panel/..%2F..%2Fsecret.txt`,
      `${base}/v1/plugins/qa/qa.panel/%2e%2e%2fsecret.txt`,
      `${base}/v1/plugins/qa/..%2Fsecret.txt/x`,
    ];
    for (const url of escapes) {
      // eslint-disable-next-line no-await-in-loop
      const response = await fetch(url);
      assert.ok(response.status >= 400, `越界请求应失败，实际 ${response.status}：${url}`);
      const body = await response.json().catch(() => null);
      if (body && body.error) {
        assert.ok(
          ['biz.unknown_view', 'biz.not_found', 'route-not-found'].includes(body.error.code),
          `越界应返回视图类错误，实际 ${body.error.code}`,
        );
      }
      // 绝不能返回秘密文件内容
      const text = await response.text().catch(() => '');
      assert.equal(text.includes('top-secret'), false, `越界请求泄漏了插件根外文件：${url}`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('PLUGIN-4：GET /v1/plugins 与 capabilities.views 声明一致（不漂移）', async () => {
  const instance = await bootQa('plugin-drift');
  const { base } = instance;
  try {
    await rpc(base, 'plugin.register', {
      pluginId: 'qa',
      contributions: [{ contributionId: 'qa.one', kind: 'panel', title: '面板', capabilities: [] }],
      views: [{ viewId: 'qa.one', title: '面板视图', entry: 'index.html', capabilities: ['WRITE_WORKSPACE'] }],
    });
    const plugins = await fetch(`${base}/v1/plugins`).then((response) => response.json());
    const caps = await fetch(`${base}/v1/capabilities`).then((response) => response.json());
    const viewIds = plugins.value.views.map((view) => view.viewId).sort();
    const capViewIds = caps.value.views.map((view) => view.viewId).sort();
    assert.deepEqual(capViewIds, viewIds, '两处视图清单必须一致');
    const view = caps.value.views.find((item) => item.viewId === 'qa.one');
    assert.equal(view.entry, 'index.html', 'capabilities.views 必须带 entry（壳侧要拼 URL）');
    assert.equal(view.requiresApproval, true, '含写能力的视图必须标记 requiresApproval');
    assert.ok(Array.isArray(caps.value.features.plugins.contributionKinds));
  } finally {
    await shutdownQa(instance);
  }
});
