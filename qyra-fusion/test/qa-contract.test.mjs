/**
 * QA · 契约一致性（P0-8 / AC1 静态部分）：错误码四类 34 个、方法表、帧/item 闭集、零依赖。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { CODES, ALL_CODES, toHttpStatus, fail } from '../src/core/errors.mjs';
import {
  METHODS, METHOD_NAMES, ITEM_TYPES, FRAME_TYPES, CONTRACT_VERSION,
} from '../src/kernel/rpc.mjs';
import { CAPABILITIES } from '../src/kernel/tools.mjs';
import { bootQa, shutdownQa } from './qa-helpers.mjs';

const PROJECT = path.resolve(fileURLToPath(import.meta.url), '..', '..');

/** 附录 A 的 34 个码（逐字抄表）。 */
const APPENDIX_A = Object.freeze([
  'transport.bad_request', 'transport.payload_too_large', 'transport.upstream_unreachable',
  'transport.timeout', 'transport.stream_closed', 'transport.token_required',
  'transport.port_unavailable',
  'biz.unknown_method', 'biz.invalid_args', 'biz.not_found', 'biz.unknown_tool',
  'biz.duplicate_tool', 'biz.invalid_tool_descriptor', 'biz.invalid_project_name',
  'biz.artifact_too_large', 'biz.invalid_mode', 'biz.unknown_host', 'biz.host_id_immutable',
  'biz.degraded_write_forbidden', 'biz.engine_unavailable', 'biz.invalid_plugin',
  'biz.unknown_view', 'biz.internal',
  'perm.approval_not_found', 'perm.storage_denied', 'perm.host_not_authorized',
  'perm.device_control_unavailable',
  'policy.approval_required', 'policy.approval_timeout', 'policy.denied_by_user',
  'policy.denied_by_plan', 'policy.denied_by_mode', 'policy.write_out_of_bounds',
  'policy.invalid_phase_transition',
]);

/** §3.2 方法表（27 个）。 */
const DOC_METHODS = Object.freeze([
  'session.create', 'session.list', 'session.get', 'session.delete', 'session.export',
  'prompt.send', 'mode.set', 'tool.list', 'tool.invoke',
  'approval.list', 'approval.respond', 'approval.revokePrefix', 'approval.listPrefixes',
  'preview.get', 'preview.open', 'preview.setPhase', 'preview.setMode',
  'artifact.list', 'artifact.save', 'artifact.archive',
  'host.list', 'host.upsert', 'host.select', 'env.report',
  'plugin.register', 'plugin.invoke', 'audit.list',
]);

test('CONTRACT-1：错误码恰好 34 个，四类分布 7/16/4/7，且与附录 A 逐项一致', () => {
  assert.equal(ALL_CODES.length, 34, `错误码应为 34 个，实际 ${ALL_CODES.length}`);
  const counts = { transport: 0, biz: 0, perm: 0, policy: 0 };
  for (const code of ALL_CODES) {
    const meta = CODES[code];
    assert.ok(meta, `码 ${code} 缺少元数据`);
    assert.ok(meta.category in counts, `码 ${code} 的分类 ${meta.category} 不属于四类`);
    assert.ok(meta.message, `码 ${code} 缺少中文文案`);
    assert.ok(meta.recovery, `码 ${code} 缺少处置建议`);
    assert.equal(typeof meta.retryable, 'boolean', `码 ${code} 缺 retryable`);
    counts[meta.category] += 1;
  }
  assert.deepEqual(counts, {
    transport: 7, biz: 16, perm: 4, policy: 7,
  }, `四类分布应为 7/16/4/7，实际 ${JSON.stringify(counts)}`);
  for (const code of APPENDIX_A) {
    assert.ok(ALL_CODES.includes(code), `附录 A 的码 ${code} 在实现中缺失`);
  }
  for (const code of ALL_CODES) {
    assert.ok(APPENDIX_A.includes(code), `实现中多出附录 A 之外的码 ${code}`);
  }
});

test('CONTRACT-2：HTTP 状态映射 —— 只有 400/404/413 走传输层，业务失败恒 200', () => {
  assert.equal(toHttpStatus(fail('transport.bad_request')), 400);
  assert.equal(toHttpStatus(fail('transport.payload_too_large')), 413);
  assert.equal(toHttpStatus(fail('route-not-found')), 404);
  for (const code of ALL_CODES) {
    if (['transport.bad_request', 'transport.payload_too_large'].includes(code)) continue;
    assert.equal(toHttpStatus(fail(code)), 200, `业务码 ${code} 的 HTTP 状态必须为 200`);
  }
});

test('CONTRACT-3：方法表覆盖 §3.2 全部 27 个方法，无遗漏无拼写漂移', () => {
  assert.equal(DOC_METHODS.length, 27);
  for (const method of DOC_METHODS) {
    assert.ok(METHOD_NAMES.includes(method), `契约方法缺失：${method}`);
    assert.ok(METHODS[method] && typeof METHODS[method].handler === 'function', `${method} 缺 handler`);
  }
  for (const method of METHOD_NAMES) {
    assert.ok(DOC_METHODS.includes(method), `实现了契约之外的方法：${method}`);
  }
});

test('CONTRACT-4：帧 5 种 / item 13 种 / 能力词表 14 项，闭集且无重复', () => {
  assert.deepEqual([...FRAME_TYPES], ['open', 'item', 'end', 'cancel', 'error']);
  assert.equal(ITEM_TYPES.length, 13, `item 类型应 13 种，实际 ${ITEM_TYPES.length}`);
  assert.equal(new Set(ITEM_TYPES).size, 13, 'item 类型不得重复');
  assert.equal(CAPABILITIES.length, 14, `能力词表应 14 项，实际 ${CAPABILITIES.length}`);
  assert.equal(new Set(CAPABILITIES).size, 14, '能力词表不得重复');
  assert.equal(CONTRACT_VERSION, 'qyra-contract/1');
});

test('CONTRACT-5：capabilities 四段齐备且限额与配置一致（真实服务）', async () => {
  const instance = await bootQa('contract-caps');
  try {
    const { base } = instance;
    const health = await fetch(`${base}/v1/health`).then((response) => response.json());
    assert.equal(health.ok, true);
    assert.equal(health.value.contract, 'qyra-contract/1');
    assert.equal(health.value.kernel, 'qyra-fusion/0.1.0');
    const caps = await fetch(`${base}/v1/capabilities`).then((response) => response.json());
    const value = caps.value;
    for (const segment of ['tools', 'views', 'hosts', 'features']) {
      assert.ok(segment in value, `capabilities 缺段：${segment}`);
    }
    assert.deepEqual(value.features.modes, ['DENY', 'PLAN', 'ASK', 'AUTO']);
    assert.equal(value.features.limits.maxRpcBytes, 8388608, 'RPC 上限应为 8MB');
    assert.equal(value.features.limits.maxArtifactBytes, 268435456, '产物上限应为 256MB');
    assert.equal(value.features.limits.eventBuffer, 2000);
    assert.equal(value.features.approval.timeoutMs, 120000, '审批超时应为 120s');
    assert.deepEqual(value.features.events.frames, ['open', 'item', 'end', 'cancel', 'error']);
    assert.equal(value.features.preview.refresh.strategy, 'double-confirm', '预览刷新策略应为双次确认');
    assert.equal(value.features.engine.kind, 'mock', '默认引擎应为 mock（本期不做真实引擎）');
    // 工具描述符五字段齐备
    for (const tool of value.tools) {
      for (const field of ['name', 'description', 'parameters', 'permissionPolicy', 'capabilities']) {
        assert.ok(field in tool, `工具 ${tool.name} 缺字段 ${field}`);
      }
      assert.ok(['AUTO_APPROVE', 'ASK'].includes(tool.permissionPolicy), `工具 ${tool.name} 的 permissionPolicy 非法`);
    }
  } finally {
    await shutdownQa(instance);
  }
});

test('CONTRACT-6（AC1①②）：package.json 无第三方依赖，src/bin 只 import node:* 与相对路径', async () => {
  const pkg = JSON.parse(await fsp.readFile(path.join(PROJECT, 'package.json'), 'utf8'));
  assert.equal('dependencies' in pkg, false, 'package.json 不得有 dependencies');
  assert.equal('devDependencies' in pkg, false, 'package.json 不得有 devDependencies');
  assert.equal(pkg.type, 'module');

  /** 递归收集 src 与 bin 下的 .mjs */
  const files = [];
  const walk = async (dir) => {
    const list = await fsp.readdir(dir, { withFileTypes: true });
    for (const entry of list) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        // eslint-disable-next-line no-await-in-loop
        await walk(full);
      } else if (entry.name.endsWith('.mjs')) {
        files.push(full);
      }
    }
  };
  await walk(path.join(PROJECT, 'src'));
  await walk(path.join(PROJECT, 'bin'));
  assert.ok(files.length >= 19, `src/bin 下应有 ≥19 个 .mjs，实际 ${files.length}`);

  const SPECIFIER = /(?:^|[\s{,(])(?:from\s+|import\s*\(\s*)['"]([^'"]+)['"]/g;
  for (const file of files) {
    // eslint-disable-next-line no-await-in-loop
    const text = await fsp.readFile(file, 'utf8');
    let match = SPECIFIER.exec(text);
    while (match) {
      const specifier = match[1];
      const ok = specifier.startsWith('node:') || specifier.startsWith('./') || specifier.startsWith('../');
      assert.ok(ok, `${path.relative(PROJECT, file)} 引入了非内置依赖：${specifier}`);
      match = SPECIFIER.exec(text);
    }
    assert.equal(/require\s*\(/.test(text), false, `${path.relative(PROJECT, file)} 使用了 require()`);
  }
  // src 文件数恰为 19（架构硬约束：不得新增第 20 个）
  const srcFiles = files.filter((file) => file.includes(`${path.sep}src${path.sep}`));
  assert.equal(srcFiles.length, 19, `src/ 必须恰好 19 个文件（架构 §2 硬约束），实际 ${srcFiles.length}`);
});
