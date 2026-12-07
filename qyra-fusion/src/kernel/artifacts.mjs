/**
 * 产物存储：项目名校验（中文原因）、重名 `_1/_2`、8 类类型标签、索引、`artifact.created`、归档。
 *
 * 次序铁律：先落盘（`rename`/`write` 完成）→ 再分配事件 `seq` → 再返回。
 * 因此 `artifact.created` 的 `seq` 一定晚于文件写完成时刻。
 */

import fsp from 'node:fs/promises';
import path from 'node:path';
import crypto from 'node:crypto';
import { fail } from '../core/errors.mjs';

/** 项目名规则。 */
export const PROJECT_NAME_RULES = Object.freeze({
  maxLength: 64,
  forbiddenChars: '/\\:*?"<>|',
  forbidDotDot: true,
  forbidDotEdge: true,
});

/** 单文件上限 256MB。 */
export const MAX_ARTIFACT_BYTES = 268435456;

/** 扩展名 → MIME。 */
const MIME_BY_EXT = Object.freeze({
  html: 'text/html; charset=utf-8',
  htm: 'text/html; charset=utf-8',
  css: 'text/css; charset=utf-8',
  js: 'text/javascript; charset=utf-8',
  mjs: 'text/javascript; charset=utf-8',
  json: 'application/json; charset=utf-8',
  txt: 'text/plain; charset=utf-8',
  md: 'text/markdown; charset=utf-8',
  pdf: 'application/pdf',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  webp: 'image/webp',
  gif: 'image/gif',
  svg: 'image/svg+xml',
  apk: 'application/vnd.android.package-archive',
  aab: 'application/octet-stream',
  jar: 'application/java-archive',
  zip: 'application/zip',
});

/** 源码类扩展名（单独落 `<project>/source/`）。 */
const SOURCE_EXTENSIONS = Object.freeze([
  'js', 'mjs', 'ts', 'tsx', 'jsx', 'py', 'kt', 'dart', 'java', 'go', 'rs', 'c', 'h', 'cpp', 'css',
]);

/**
 * 项目名校验（返回规范化名称，不合法抛 `biz.invalid_project_name`）。
 * @param {string} raw
 * @returns {string}
 */
export function validateProjectName(raw) {
  const name = typeof raw === 'string' ? raw : String(raw == null ? '' : raw);
  if (!name || !name.trim()) {
    throw fail('biz.invalid_project_name', '项目名不合法：项目名不能为空');
  }
  if (name.length > PROJECT_NAME_RULES.maxLength) {
    throw fail('biz.invalid_project_name', `项目名不合法：项目名不能超过 ${PROJECT_NAME_RULES.maxLength} 个字符`);
  }
  for (const char of PROJECT_NAME_RULES.forbiddenChars) {
    if (name.includes(char)) {
      throw fail(
        'biz.invalid_project_name',
        `项目名不合法：项目名不能包含以下字符 ${PROJECT_NAME_RULES.forbiddenChars}`,
      );
    }
  }
  if (PROJECT_NAME_RULES.forbidDotDot && name.includes('..')) {
    throw fail('biz.invalid_project_name', '项目名不合法：项目名不能包含 ..');
  }
  if (PROJECT_NAME_RULES.forbidDotEdge && name.startsWith('.')) {
    throw fail('biz.invalid_project_name', '项目名不合法：项目名不能以 . 开头');
  }
  if (PROJECT_NAME_RULES.forbidDotEdge && name.endsWith('.')) {
    throw fail('biz.invalid_project_name', '项目名不合法：项目名不能以 . 结尾');
  }
  if (name.trim() !== name) {
    throw fail('biz.invalid_project_name', '项目名不合法：项目名首尾不能有空白');
  }
  return name;
}

/**
 * 类型标签（8 类）。
 * @param {string} fileName
 * @returns {'APK'|'AAB'|'JAR'|'ZIP'|'TXT'|'PDF'|'图片'|'文件'}
 */
export function typeLabelOf(fileName) {
  const ext = path.extname(String(fileName || '')).replace(/^\./, '').toLowerCase();
  switch (ext) {
    case 'apk': return 'APK';
    case 'aab': return 'AAB';
    case 'jar': return 'JAR';
    case 'zip': return 'ZIP';
    case 'txt': return 'TXT';
    case 'pdf': return 'PDF';
    case 'png':
    case 'jpg':
    case 'jpeg':
    case 'webp':
    case 'gif':
    case 'svg':
    case 'bmp': return '图片';
    default: return '文件';
  }
}

/**
 * @param {string} ext
 * @returns {string}
 */
function mimeOf(ext) {
  return MIME_BY_EXT[ext] || 'application/octet-stream';
}

/**
 * @param {string} dir
 * @param {string} fileName
 * @returns {Promise<string>} 不覆盖已存在文件的名字（`a.apk` → `a_1.apk` → `a_2.apk`）
 */
export async function uniqueTarget(dir, fileName) {
  const ext = path.extname(fileName);
  const stem = path.basename(fileName, ext);
  let candidate = fileName;
  let index = 0;
  for (;;) {
    const exists = await fsp.stat(path.join(dir, candidate)).then(() => true, () => false);
    if (!exists) return candidate;
    index += 1;
    candidate = `${stem}_${index}${ext}`;
  }
}

/** 产物 ID 计数器。 */
const ARTIFACT_COUNTER = { seq: 0 };

/**
 * @returns {string}
 */
function nextArtifactId() {
  ARTIFACT_COUNTER.seq = (ARTIFACT_COUNTER.seq + 1) % 46656;
  const clock = Date.now().toString(36).padStart(8, '0');
  return `a_${clock}${ARTIFACT_COUNTER.seq.toString(36).padStart(3, '0')}`;
}

export class ArtifactStore {
  /**
   * @param {{root: string, index: import('../store/repos.mjs').ArtifactIndex,
   *   bus: import('../core/bus.mjs').EventBus,
   *   audit?: {record: (entry: Record<string, unknown>) => Promise<unknown>}|null,
   *   now?: () => number}} options
   */
  constructor(options) {
    this.root = path.resolve(options.root);
    this.index = options.index;
    this.bus = options.bus;
    this.audit = options.audit || null;
    this.now = typeof options.now === 'function' ? options.now : Date.now;
  }

  /**
   * @param {string} raw
   * @returns {string}
   */
  validateProjectName(raw) {
    return validateProjectName(raw);
  }

  /**
   * @param {string} fileName
   * @returns {string}
   */
  typeLabelOf(fileName) {
    return typeLabelOf(fileName);
  }

  /**
   * 落盘一个产物（重名不覆盖）。
   * @param {{project: string, fileName: string, text?: string,
   *   contentBase64?: string, sessionId?: string|null, source?: string,
   *   turnId?: string|null}} input
   * @returns {Promise<Record<string, any>>} Artifact
   */
  async save(input) {
    const project = validateProjectName(input.project);
    const rawName = String(input.fileName == null ? '' : input.fileName);
    const fileName = path.basename(rawName);
    if (!fileName || fileName !== rawName || fileName === '.' || fileName === '..') {
      throw fail('biz.invalid_args', `文件名不合法（不能含目录分隔符）：${rawName}`);
    }
    const extension = path.extname(fileName).replace(/^\./, '').toLowerCase();
    /** @type {Buffer} */
    let buffer;
    if (typeof input.contentBase64 === 'string' && input.contentBase64.length > 0) {
      buffer = Buffer.from(input.contentBase64, 'base64');
    } else {
      buffer = Buffer.from(String(input.text == null ? '' : input.text), 'utf8');
    }
    if (buffer.length > MAX_ARTIFACT_BYTES) {
      throw fail('biz.artifact_too_large', `产物超过单文件上限（256MB）：${buffer.length} 字节`);
    }
    const useSource = SOURCE_EXTENSIONS.includes(extension);
    const dir = useSource ? path.join(this.root, project, 'source') : path.join(this.root, project);
    await fsp.mkdir(dir, { recursive: true });
    const finalName = await uniqueTarget(dir, fileName);
    const absPath = path.join(dir, finalName);
    await fsp.writeFile(absPath, buffer);
    const stat = await fsp.stat(absPath);
    const sha256 = crypto.createHash('sha256').update(buffer).digest('hex');
    const id = nextArtifactId();
    /** @type {Record<string, any>} */
    const artifact = {
      id,
      project,
      fileName: finalName,
      extension,
      mime: mimeOf(extension),
      typeLabel: typeLabelOf(finalName),
      sizeBytes: stat.size,
      lastModified: new Date(stat.mtimeMs).toISOString(),
      path: absPath,
      uri: `/v1/artifacts/${id}/raw`,
      sha256,
      sessionId: input.sessionId || null,
      source: input.source || 'user',
    };
    // 先分配 seq，再由工厂生成 payload：`artifact.created.seq` 必须等于它自己那一帧的 seq，
    // 不能"写 0 再事后回填"（回填时帧已经广播出去了）。
    const frame = await this.bus.append(
      String(input.sessionId || 'artifact'),
      {
        type: 'item',
        itemType: 'artifact.created',
        turnId: input.turnId || undefined,
      },
      (seq) => ({ ...artifact, seq }),
    );
    artifact.seq = frame.seq;
    await this.index.add(artifact);
    if (this.audit) {
      await this.audit.record({
        kind: 'artifact',
        sessionId: artifact.sessionId,
        toolName: null,
        decision: null,
        code: null,
        paths: [`${project}/${finalName}`],
        meta: {
          artifactId: id, sha256, sizeBytes: stat.size, seq: artifact.seq,
        },
      }).catch(() => {});
    }
    return artifact;
  }

  /**
   * 归档到另一个项目（同 ID，改路径）。
   * @param {string} artifactId
   * @param {string} targetProject
   * @returns {Promise<Record<string, any>>}
   */
  async archive(artifactId, targetProject) {
    const artifact = this.get(artifactId);
    const project = validateProjectName(targetProject);
    const dir = path.join(this.root, project);
    await fsp.mkdir(dir, { recursive: true });
    const finalName = await uniqueTarget(dir, artifact.fileName);
    const absPath = path.join(dir, finalName);
    await fsp.rename(artifact.path, absPath).catch(async () => {
      await fsp.copyFile(artifact.path, absPath);
      await fsp.rm(artifact.path, { force: true });
    });
    const stat = await fsp.stat(absPath);
    /** @type {Record<string, any>} */
    const next = {
      ...artifact,
      project,
      fileName: finalName,
      extension: path.extname(finalName).replace(/^\./, '').toLowerCase(),
      sizeBytes: stat.size,
      lastModified: new Date(stat.mtimeMs).toISOString(),
      path: absPath,
    };
    await this.index.add(next);
    if (this.audit) {
      await this.audit.record({
        kind: 'artifact',
        sessionId: next.sessionId,
        code: null,
        paths: [`${project}/${finalName}`],
        meta: { artifactId: next.id, archivedTo: project },
      }).catch(() => {});
    }
    return next;
  }

  /**
   * @param {string} id
   * @returns {Record<string, any>}
   */
  get(id) {
    return this.index.get(id);
  }

  /**
   * @param {{project?: string, sessionId?: string}} filter
   * @returns {Array<Record<string, any>>}
   */
  list(filter = {}) {
    return this.index.list(filter);
  }
}
