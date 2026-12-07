/**
 * 工具注册表（AC 描述符校验/查重/保序）+ 内置工具清单与能力词表。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import {
  CAPABILITIES, ToolRegistry, createBuiltinTools, validateDescriptor,
} from '../src/kernel/tools.mjs';
import { classify } from '../src/kernel/policy.mjs';

/**
 * @param {Record<string, any>=} overrides
 * @returns {Record<string, any>}
 */
function descriptor(overrides = {}) {
  return {
    name: 'demo.read',
    description: '示例只读工具',
    parameters: { path: { type: 'STRING', required: true, description: '相对路径' } },
    permissionPolicy: 'AUTO_APPROVE',
    capabilities: ['READ_WORKSPACE'],
    ...overrides,
  };
}

test('能力词表实有 14 项且无重复', () => {
  assert.equal(CAPABILITIES.length, 14);
  assert.equal(new Set(CAPABILITIES).size, 14);
  for (const cap of ['READ_WORKSPACE', 'WRITE_WORKSPACE', 'EXECUTE_COMMANDS', 'CONTROL_DEVICE', 'READ_DEVICE_SCREEN']) {
    assert.ok(CAPABILITIES.includes(cap), `缺少能力：${cap}`);
  }
});

test('描述符缺字段 → biz.invalid_tool_descriptor', () => {
  for (const field of ['name', 'description', 'parameters', 'permissionPolicy', 'capabilities']) {
    const broken = descriptor();
    delete broken[field];
    assert.throws(
      () => validateDescriptor(broken),
      (error) => error.code === 'biz.invalid_tool_descriptor',
      `缺 ${field} 应报错`,
    );
  }
});

test('描述符字段值不合法 → biz.invalid_tool_descriptor', () => {
  assert.throws(() => validateDescriptor(descriptor({ name: 'nope' })), (e) => e.code === 'biz.invalid_tool_descriptor');
  assert.throws(() => validateDescriptor(descriptor({ description: '   ' })), (e) => e.code === 'biz.invalid_tool_descriptor');
  assert.throws(() => validateDescriptor(descriptor({ permissionPolicy: 'MAYBE' })), (e) => e.code === 'biz.invalid_tool_descriptor');
  assert.throws(() => validateDescriptor(descriptor({ capabilities: [] })), (e) => e.code === 'biz.invalid_tool_descriptor');
  assert.throws(
    () => validateDescriptor(descriptor({ capabilities: ['WRITE_WORLD'] })),
    (e) => e.code === 'biz.invalid_tool_descriptor',
  );
});

test('D8：含路径参数名但未声明工作区能力 → biz.invalid_tool_descriptor', () => {
  assert.throws(
    () => validateDescriptor(descriptor({ capabilities: ['NETWORK_READ'] })),
    (error) => {
      assert.equal(error.code, 'biz.invalid_tool_descriptor');
      assert.ok(error.message.includes('READ_WORKSPACE'));
      return true;
    },
  );
});

test('同名工具 → biz.duplicate_tool，且首注册生效', () => {
  const registry = new ToolRegistry();
  registry.register(descriptor(), async () => ({ ok: true, value: {} }));
  assert.throws(
    () => registry.register(descriptor({ description: '后注册的描述' }), async () => ({})),
    (error) => error.code === 'biz.duplicate_tool',
  );
  assert.equal(registry.list().length, 1);
  assert.equal(registry.list()[0].description, '示例只读工具');
});

test('list() 顺序 = 注册顺序（保序）', () => {
  const registry = new ToolRegistry();
  const names = ['z.first', 'a.second', 'm.third'];
  for (const name of names) {
    registry.register(descriptor({ name }), async () => ({ ok: true, value: {} }));
  }
  assert.deepEqual(registry.list().map((tool) => tool.name), names);
});

test('未注册工具 → biz.unknown_tool', () => {
  const registry = new ToolRegistry();
  assert.throws(() => registry.get('nope.nope'), (error) => error.code === 'biz.unknown_tool');
});

test('内置工具 ≥ 8 个，覆盖只读/写入/执行/设备控制', () => {
  const registry = new ToolRegistry();
  for (const builtin of createBuiltinTools({})) {
    registry.register(builtin.descriptor, builtin.handler);
  }
  const tools = registry.list();
  assert.ok(tools.length >= 8, `内置工具应 ≥ 8，实际 ${tools.length}`);
  const names = tools.map((tool) => tool.name);
  for (const required of ['fs.read', 'fs.write', 'fs.list', 'fs.edit', 'shell.exec', 'search.grep', 'todo.write', 'device.screen', 'device.tap']) {
    assert.ok(names.includes(required), `缺少内置工具：${required}`);
  }
  const classes = new Set(tools.map((tool) => classify(tool.capabilities)));
  assert.deepEqual([...classes].sort(), ['DEVICE', 'READ', 'WRITE']);

  const tap = registry.get('device.tap');
  assert.equal(tap.permissionPolicy, 'ASK');
  assert.ok(tap.capabilities.includes('CONTROL_DEVICE'));
  assert.equal(classify(tap.capabilities), 'DEVICE');

  const shell = registry.get('shell.exec');
  assert.ok(shell.capabilities.includes('EXECUTE_COMMANDS'));
  assert.deepEqual(Object.keys(shell.parameters).sort(), ['argv', 'cwd', 'timeoutMs']);

  // 每个内置工具的 handler 必须是函数（无占位实现）
  for (const tool of tools) {
    assert.equal(typeof registry.get(tool.name).handler, 'function', `${tool.name} 缺 handler`);
  }
});
