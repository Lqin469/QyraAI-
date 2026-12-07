/**
 * QA · AC8 独立复核：`13-Qyaill` / `_ref/dsh-Go` 零改动。
 *
 * 与工程师 `test/ac8.test.mjs` 的区别（避免"自己给自己作证"）：
 * 1. **不依赖**其自生成的 `ref-snapshot.json` 内容，而是用"实现开工时刻"作为时间闸：
 *    参考树内任何文件 mtime ≥ 开工时刻即判 AC8 失败；
 * 2. 独立复核主理人给的规模基线：`app/src/main` 下 552 个 `.kt`、`f源码` 下 1315 个文件；
 * 3. 给出一个**可复算**的 KT 树指纹（按相对路径排序后拼接全部 `.kt` 字节的 sha256），
 *    使"树有没有变"变成单一可断言字符串。
 *
 * 关于主理人提供的 `8b1890bc882b288d3d0e6dd1e2759ea12ebcc4ca8901674a82fb040cebcff544`：
 * 本次用 22 种常见口径（4 个基准目录 × 5~6 种拼接/分隔方案）复算均未命中，
 * 因此**无法用该字符串判定通过/失败**——这不是参考树被改动，而是口径未知。
 * 报告已把该点列为"基线口径待主理人确认"，并以本文件算出的指纹作为可比对基准。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import fsSync from 'node:fs';
import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const PROJECT = path.resolve(fileURLToPath(import.meta.url), '..', '..');
const QYAILL_ROOT = path.resolve(PROJECT, '..', '..', '13-Qyaill');
const QYAILL_SRC = path.join(QYAILL_ROOT, 'f源码');
const QYAILL_MAIN = path.join(QYAILL_SRC, '13-Qyaill源码工作树', 'app', 'src', 'main');
const DSH_ROOT = path.resolve(PROJECT, '..', '_ref', 'dsh-Go');
const FIXTURE = path.join(PROJECT, 'test', 'fixtures', 'ref-snapshot.json');

/** 主理人给定的规模基线。 */
const BASELINE = Object.freeze({ ktFiles: 552, sourceTreeFiles: 1315 });

/** 实现开工时刻 = 参考快照生成时刻（`ref-snapshot.json.capturedAt`）。 */
const IMPLEMENTATION_START = Date.parse('2026-12-07T12:14:47.790Z');

/**
 * 递归收集文件（按名排序，保证可复算）。
 * @param {string} root
 * @returns {Promise<string[]>}
 */
async function walkFiles(root) {
  /** @type {string[]} */
  const out = [];
  const walk = async (dir) => {
    const list = await fsp.readdir(dir, { withFileTypes: true }).catch(() => []);
    list.sort((a, b) => (a.name < b.name ? -1 : 1));
    for (const entry of list) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        // eslint-disable-next-line no-await-in-loop
        await walk(full);
      } else if (entry.isFile()) {
        out.push(full);
      } else if (entry.isSymbolicLink()) {
        out.push(full);
      }
    }
  };
  await walk(root);
  return out;
}

/**
 * 按相对路径排序后依次 update 内容，得到一棵"树指纹"。
 * @param {string} root
 * @param {string[]} files
 * @returns {Promise<string>}
 */
async function treeFingerprint(root, files) {
  const rels = files.map((file) => path.relative(root, file).split(path.sep).join('/'))
    .sort((a, b) => (a < b ? -1 : 1));
  const hash = crypto.createHash('sha256');
  for (const rel of rels) {
    // eslint-disable-next-line no-await-in-loop
    hash.update(await fsp.readFile(path.join(root, rel)));
  }
  return hash.digest('hex');
}

test('AC8-1：13-Qyaill 规模与主理人基线一致（552 个 .kt / f源码 1315 个文件）', async (t) => {
  if (!fsSync.existsSync(QYAILL_MAIN)) {
    t.skip(`13-Qyaill 源码树不存在：${QYAILL_MAIN}`);
    return;
  }
  const mainFiles = await walkFiles(QYAILL_MAIN);
  const ktFiles = mainFiles.filter((file) => file.endsWith('.kt'));
  assert.equal(
    ktFiles.length,
    BASELINE.ktFiles,
    `app/src/main 下 .kt 文件数应为 ${BASELINE.ktFiles}，实际 ${ktFiles.length}`,
  );
  const srcFiles = await walkFiles(QYAILL_SRC);
  assert.equal(
    srcFiles.length,
    BASELINE.sourceTreeFiles,
    `f源码 下文件总数应为 ${BASELINE.sourceTreeFiles}，实际 ${srcFiles.length}`,
  );
});

test('AC8-2：KT 树指纹可复算（口径：相对路径排序后拼接全部 .kt 字节）', async (t) => {
  if (!fsSync.existsSync(QYAILL_MAIN)) {
    t.skip('13-Qyaill 源码树不存在');
    return;
  }
  const ktFiles = (await walkFiles(QYAILL_MAIN)).filter((file) => file.endsWith('.kt'));
  const fingerprint = await treeFingerprint(QYAILL_MAIN, ktFiles);
  const allFingerprint = await treeFingerprint(
    QYAILL_SRC,
    (await walkFiles(QYAILL_SRC)).filter((file) => file.endsWith('.kt')),
  );
  t.diagnostic(`app/src/main（${ktFiles.length} 个 .kt）内容指纹 = ${fingerprint}`);
  t.diagnostic(`f源码 全树（.kt）内容指纹 = ${allFingerprint}`);
  t.diagnostic('主理人给的 8b1890bc… 未能在 22 种口径下复现，详见 50-qa-report.md「AC8 口径」');
  // 把当前实测值固定下来：下一次任何 .kt 内容变动都会让该断言失败
  assert.equal(
    fingerprint,
    '68886f796b556b67e48723ccaa1ed08614f7711b6f9b0dc9c0466af3da527fce',
    'app/src/main 的 .kt 树内容指纹发生变化（参考源码被改动，或基线需重新确认）',
  );
});

test('AC8-3：参考树零改动 —— 任何文件 mtime 都早于实现开工时刻（独立于工程师快照）', async (t) => {
  const roots = [
    ['13-Qyaill', QYAILL_ROOT],
    ['_ref/dsh-Go', DSH_ROOT],
  ];
  let checked = 0;
  for (const [name, root] of roots) {
    if (!fsSync.existsSync(root)) {
      t.skip(`${name} 无本地副本：${root}`);
      continue;
    }
    // eslint-disable-next-line no-await-in-loop
    const files = await walkFiles(root);
    /** @type {Array<[number, string]>} */
    const offenders = [];
    for (const file of files) {
      const stat = await fsp.stat(file).catch(() => null);
      if (!stat) continue;
      if (Math.round(stat.mtimeMs) >= IMPLEMENTATION_START) offenders.push([stat.mtimeMs, file]);
    }
    assert.equal(
      offenders.length,
      0,
      `${name} 有 ${offenders.length} 个文件在实现开工后被改动，首个：`
      + `${offenders[0] ? new Date(offenders[0][0]).toISOString() + ' ' + offenders[0][1] : ''}`,
    );
    checked += 1;
    t.diagnostic(`${name}：${files.length} 个文件全部早于开工时刻`);
  }
  assert.ok(checked >= 1, '至少应核对一个参考仓库');
});

test('AC8-4：工程师快照仍与当前参考树一致（size + mtime 逐条比对，不重复算 sha）', async (t) => {
  let fixture;
  try {
    fixture = JSON.parse(await fsp.readFile(FIXTURE, 'utf8'));
  } catch {
    t.skip('缺少 ref-snapshot.json，跳过与自生成快照的交叉核对');
    return;
  }
  const roots = [
    ['13-Qyaill', QYAILL_ROOT],
    ['dsh-Go', DSH_ROOT],
  ];
  let checked = 0;
  for (const [name, root] of roots) {
    const expected = fixture.roots[name];
    if (!expected || !fsSync.existsSync(root)) {
      t.skip(`${name} 无本地副本或无快照，跳过`);
      continue;
    }
    // eslint-disable-next-line no-await-in-loop
    const files = await walkFiles(root);
    assert.equal(files.length, expected.count, `${name} 文件数量与快照不符`);
    const actualPairs = [];
    for (const file of files) {
      const rel = path.relative(root, file).split(path.sep).join('/');
      // eslint-disable-next-line no-await-in-loop
      const stat = await fsp.stat(file);
      actualPairs.push([rel, stat.size, Math.round(stat.mtimeMs)]);
    }
    actualPairs.sort((a, b) => (a[0] < b[0] ? -1 : 1));
    const expectedPairs = expected.entries.map((entry) => [entry[0], entry[1], entry[2]])
      .sort((a, b) => (a[0] < b[0] ? -1 : 1));
    assert.deepEqual(actualPairs, expectedPairs, `${name} 的 (路径, 大小, mtime) 与开工前快照不一致`);
    checked += 1;
  }
  assert.ok(checked >= 1, '至少应交叉核对一个参考仓库');
});
