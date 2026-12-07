/**
 * AC8：回退边界核对 —— 对 `13-Qyaill` 与 `_ref/dsh-Go` 做 (相对路径, size, mtimeMs, sha256) 快照比对。
 *
 * 快照在实现开始**之前**生成（`test/fixtures/ref-snapshot.json`），因此能证明实现过程
 * 没有改动参考仓库。缺失副本时显式 skip 并打印原因。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import fsSync from 'node:fs';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const PROJECT = path.resolve(fileURLToPath(import.meta.url), '..', '..');
const FIXTURE = path.join(PROJECT, 'test', 'fixtures', 'ref-snapshot.json');
const REF_ROOT = path.resolve(PROJECT, '..', '_ref', 'dsh-Go');
const QYAILL_ROOT = path.resolve(PROJECT, '..', '..', '13-Qyaill');

/**
 * @param {string} root
 * @returns {Promise<Array<[string, number, number, string|null]>>}
 */
async function snapshotOf(root) {
  /** @type {Array<[string, number, number, string|null]>} */
  const entries = [];
  /** @param {string} dir */
  const walk = async (dir) => {
    let list = [];
    try {
      list = await fsp.readdir(dir, { withFileTypes: true });
    } catch {
      return;
    }
    list.sort((a, b) => (a.name < b.name ? -1 : 1));
    for (const entry of list) {
      const full = path.join(dir, entry.name);
      const rel = path.relative(root, full).split(path.sep).join('/');
      if (entry.isDirectory()) {
        // eslint-disable-next-line no-await-in-loop
        await walk(full);
      } else if (entry.isFile()) {
        // eslint-disable-next-line no-await-in-loop
        const stat = await fsp.stat(full);
        let sha = null;
        if (stat.size <= 1048576) {
          try {
            sha = crypto.createHash('sha256').update(fsSync.readFileSync(full)).digest('hex');
          } catch {
            sha = null;
          }
        }
        entries.push([rel, stat.size, Math.round(stat.mtimeMs), sha]);
      }
    }
  };
  await walk(root);
  return entries;
}

test('AC8：13-Qyaill 与 dsh-Go 零改动（size/mtime/sha256 快照比对）', async (t) => {
  let fixture = null;
  try {
    fixture = JSON.parse(await fsp.readFile(FIXTURE, 'utf8'));
  } catch {
    assert.fail(`缺少快照文件：${FIXTURE}（应在实现开始前生成）`);
  }
  const roots = [
    ['13-Qyaill', QYAILL_ROOT],
    ['dsh-Go', REF_ROOT],
  ];
  let checked = 0;
  for (const [name, root] of roots) {
    const exists = fsSync.existsSync(root);
    const expected = fixture.roots[name];
    if (!exists) {
      // 计划：无本地副本时显式 skip 并打印原因
      t.skip(`${name} 无本地副本：${root}（快照记录 ${expected ? expected.count : 0} 个文件）`);
      continue;
    }
    // eslint-disable-next-line no-await-in-loop
    const actual = await snapshotOf(root);
    assert.equal(actual.length, expected.count, `${name} 文件数量变化`);
    assert.deepEqual(actual, expected.entries, `${name} 内容/时间戳发生变化（AC8 失败）`);
    checked += 1;
  }
  assert.ok(checked >= 1, '至少要核对一个参考仓库');
});

test('交付目录与参考仓库不重叠（只写 QyraAI/qyra-fusion）', () => {
  assert.equal(PROJECT.startsWith(QYAILL_ROOT), false);
  assert.equal(PROJECT.startsWith(REF_ROOT), false);
  assert.equal(PROJECT.startsWith(path.resolve(PROJECT, '..')), true);
});
