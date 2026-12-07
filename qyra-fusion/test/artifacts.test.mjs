/**
 * 产物存储（AC5）：重名 `_1/_2` 不覆盖、sha256 一致、6 条非法项目名中文原因、
 * 8 类类型标签、索引字段、`artifact.created` 先落盘再返回、归档。
 */

import test from 'node:test';
import assert from 'node:assert/strict';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { ArtifactStore, PROJECT_NAME_RULES, typeLabelOf, validateProjectName } from '../src/kernel/artifacts.mjs';
import { ArtifactIndex } from '../src/store/repos.mjs';
import { EventBus } from '../src/core/bus.mjs';
import { appendJsonl, readJsonl } from '../src/store/atomic.mjs';

/**
 * @returns {Promise<{store: ArtifactStore, dir: string, index: ArtifactIndex, eventsFile: string}>}
 */
async function makeStore() {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'qyra-art-'));
  const artifactRoot = path.join(dir, 'artifacts');
  const eventsFile = path.join(dir, 'events.jsonl');
  const index = new ArtifactIndex({ artifactRoot });
  await index.load();
  const bus = new EventBus({
    bufferSize: 100,
    persist: async (_sessionId, frame) => {
      await appendJsonl(eventsFile, frame);
    },
  });
  const store = new ArtifactStore({
    root: artifactRoot,
    index,
    bus,
    now: () => 1_700_000_000_000,
  });
  return {
    store, dir, index, eventsFile,
  };
}

test('同字节流保存 3 次 → 3 个文件 a.apk/a_1.apk/a_2.apk，sha256 相同', async () => {
  const { store, dir } = await makeStore();
  const contentBase64 = Buffer.from('APK-BYTES-0123456789').toString('base64');
  const first = await store.save({
    project: 'demo', fileName: 'a.apk', contentBase64, sessionId: 's_1',
  });
  const second = await store.save({
    project: 'demo', fileName: 'a.apk', contentBase64, sessionId: 's_1',
  });
  const third = await store.save({
    project: 'demo', fileName: 'a.apk', contentBase64, sessionId: 's_1',
  });
  assert.deepEqual([first.fileName, second.fileName, third.fileName], ['a.apk', 'a_1.apk', 'a_2.apk']);
  assert.equal(first.sha256, second.sha256);
  assert.equal(second.sha256, third.sha256);
  assert.equal(first.typeLabel, 'APK');
  const files = await fsp.readdir(path.join(dir, 'artifacts', 'demo'));
  assert.equal(files.filter((name) => name.endsWith('.apk')).length, 3);
});

test('6 条非法项目名各返回 biz.invalid_project_name + 中文原因', async () => {
  const cases = [
    { name: '', hint: '不能为空' },
    { name: 'a'.repeat(PROJECT_NAME_RULES.maxLength + 1), hint: '不能超过' },
    { name: 'a/b', hint: '不能包含' },
    { name: 'a..b', hint: '..' },
    { name: '.hidden', hint: '不能以 . 开头' },
    { name: 'trailing.', hint: '不能以 . 结尾' },
  ];
  for (const item of cases) {
    assert.throws(
      () => validateProjectName(item.name),
      (error) => {
        assert.equal(error.code, 'biz.invalid_project_name');
        assert.ok(error.message.includes(item.hint), `原因应含「${item.hint}」，实际：${error.message}`);
        return true;
      },
      `应拒绝项目名：${JSON.stringify(item.name)}`,
    );
  }
  const { store } = await makeStore();
  await assert.rejects(
    () => store.save({ project: 'a*b', fileName: 'x.txt', text: 'x' }),
    (error) => error.code === 'biz.invalid_project_name' && error.message.includes('不能包含'),
  );
  assert.equal(validateProjectName('demo'), 'demo');
});

test('8 类类型标签全覆盖', () => {
  assert.equal(typeLabelOf('a.apk'), 'APK');
  assert.equal(typeLabelOf('a.aab'), 'AAB');
  assert.equal(typeLabelOf('a.jar'), 'JAR');
  assert.equal(typeLabelOf('a.zip'), 'ZIP');
  assert.equal(typeLabelOf('a.txt'), 'TXT');
  assert.equal(typeLabelOf('a.pdf'), 'PDF');
  assert.equal(typeLabelOf('a.png'), '图片');
  assert.equal(typeLabelOf('a.bin'), '文件');
  assert.equal(typeLabelOf('no-ext'), '文件');
});

test('索引项含 10 个必备字段且可读回', async () => {
  const { store, index } = await makeStore();
  const artifact = await store.save({
    project: 'demo', fileName: 'index.html', text: '<h1>hi</h1>', sessionId: 's_1',
  });
  for (const key of [
    'id', 'project', 'fileName', 'extension', 'mime', 'typeLabel',
    'sizeBytes', 'lastModified', 'path', 'uri', 'sha256',
  ]) {
    assert.ok(key in artifact, `索引项缺字段：${key}`);
  }
  assert.equal(artifact.mime, 'text/html; charset=utf-8');
  assert.equal(artifact.uri, `/v1/artifacts/${artifact.id}/raw`);
  assert.equal(artifact.sessionId, 's_1');
  const loaded = index.get(artifact.id);
  assert.equal(loaded.fileName, 'index.html');
  assert.ok(await fsp.readFile(artifact.path, 'utf8'));
  assert.equal(store.list({ project: 'demo' }).length, 1);
});

test('artifact.created 在 save() 返回前已写入 events.jsonl', async () => {
  const { store, eventsFile } = await makeStore();
  const artifact = await store.save({
    project: 'demo', fileName: 'ok.txt', text: 'ok', sessionId: 's_1',
  });
  const frames = await readJsonl(eventsFile);
  const created = frames.filter((frame) => frame.itemType === 'artifact.created');
  assert.equal(created.length, 1);
  assert.equal(created[0].payload.id, artifact.id);
  assert.equal(created[0].seq, artifact.seq);
  assert.ok(created[0].seq > 0, 'seq 必须已分配');
});

test('非法文件名（含目录分隔符）→ biz.invalid_args', async () => {
  const { store } = await makeStore();
  await assert.rejects(
    () => store.save({ project: 'demo', fileName: '../evil.txt', text: 'x' }),
    (error) => error.code === 'biz.invalid_args',
  );
});

test('归档到另一个项目：路径变更、内容不变、索引同 ID', async () => {
  const { store, index } = await makeStore();
  const artifact = await store.save({
    project: 'demo', fileName: 'a.zip', text: 'zip-content', sessionId: 's_1',
  });
  const archived = await store.archive(artifact.id, 'delivery');
  assert.equal(archived.id, artifact.id);
  assert.equal(archived.project, 'delivery');
  assert.equal(archived.sha256, artifact.sha256);
  assert.ok(archived.path.includes(path.join('artifacts', 'delivery')));
  assert.equal(index.get(artifact.id).project, 'delivery');
  await assert.rejects(
    () => store.archive(artifact.id, '.bad'),
    (error) => error.code === 'biz.invalid_project_name',
  );
});
