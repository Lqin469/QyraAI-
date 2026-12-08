// 文件选择 —— 「文档 / 代码 / 压缩包」这条链路的 Dart 侧一半。
//
// 为什么系统选择器不放这里：Android 的 ACTION_OPEN_DOCUMENT 必须由宿主（Compose /
// Kotlin）发起并把 activity result 转回 Flutter，Dart 侧拿不到 SAF 的返回。
// 所以本文件只做三件事，且都必须是**纯函数式**的、可单测的：
//   1. 调通道 `pickFiles`，把宿主返回的 Map 解成 [QyraAttachment]；
//   2. 按白名单 / 单文件 20 MB / 单批 60 MB 三条闸门过滤；
//   3. 把「为什么没加进来」拼成现成的中文句子，页面层直接丢给 SnackBar。
//
// 判重**故意不在这里做**：判重键是文件名（同一张图被相册和文件选择器各选一次时
// 路径不同、名字相同），而文件名只有页面层知道全部已选列表。放在这里会漏判。

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../widgets/qyra_attachment_strip.dart';

/// 一次文件选择的结果。
@immutable
class QyraDocumentPick {
  const QyraDocumentPick({
    required this.accepted,
    required this.notices,
    required this.cancelled,
    this.busy = false,
  });

  /// 空结果：取消、通道不可用、宿主没实现，全都退化成它。
  static const QyraDocumentPick empty = QyraDocumentPick(
    accepted: <QyraAttachment>[],
    notices: <String>[],
    cancelled: false,
  );

  /// 通过全部闸门、可以进附件列表的文件。
  final List<QyraAttachment> accepted;

  /// 给 SnackBar 用的现成中文句子（已合并、已排序，页面层直接显示）。
  final List<String> notices;

  /// 用户主动取消。取消时 [notices] 一定为空 —— 取消不是错误，不该弹任何提示。
  final bool cancelled;

  /// 宿主上一次选择还在飞（它的 in-flight 闸门没落）。
  ///
  /// 单独一个标志而不是塞进 [notices]：页面层要据此**保持「仍在等待」状态并重置
  /// 看门狗**，光有一条文案做不了这件事。文案由页面层负责，这里不带。
  final bool busy;
}

/// 走宿主通道的文件选择器。
class QyraDocumentPicker {
  const QyraDocumentPicker();

  /// 与 [QyraHost] 同一个通道。这里只 `invokeMethod`，不注册 handler，
  /// 所以和宿主的回调注册不会互相顶掉。
  static const MethodChannel _channel = MethodChannel('qyra/host');

  /// 单文件上限 20 MB。
  ///
  /// 选这个数不是为了省流量（本轮根本不上传），而是为了让「附件条里躺着一个
  /// 200 MB 的视频压缩包、发送时卡死主线程」这种事在入口就被拦住。
  static const int perFileBytes = 20 * 1024 * 1024;

  /// 单批累计上限 60 MB。
  static const int batchBytes = 60 * 1024 * 1024;

  /// 扩展名白名单（不含点，全小写）。
  ///
  /// 白名单而非黑名单：宿主可能返回任何文件，黑名单永远漏。这里列的是「对话里
  /// 真会用到」的四类，其余一律拒，并如实告诉用户是扩展名不支持。
  static const Set<String> _documents = {
    'pdf', 'doc', 'docx', 'txt', 'md', 'markdown', 'rtf', 'csv',
    'xls', 'xlsx', 'ppt', 'pptx',
  };

  static const Set<String> _code = {
    'dart', 'kt', 'java', 'py', 'js', 'ts', 'tsx', 'jsx', 'go', 'rs', 'c', 'h',
    'cpp', 'hpp', 'cs', 'rb', 'php', 'swift', 'sh', 'yaml', 'yml', 'json', 'xml',
    'toml', 'gradle', 'sql', 'html', 'css', 'vue',
  };

  static const Set<String> _archives = {'zip', 'tar', 'gz', '7z', 'rar'};

  /// 图片单独列一份，因为它是唯一影响 `isImage` 的类别。
  ///
  /// 与 [QyraAttachmentPicker._imageExtensions] 同一套取值：那边是私有成员，
  /// 跨文件引用不了，这里复制一份常量而不是把它提成公共 API —— 两个文件的
  /// 关注点不同，硬共享反而会让「相册判图」和「文件判图」互相牵制。
  static const Set<String> _images = {
    'jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'heic', 'heif',
  };

  static final Set<String> _allowed = {
    ..._documents,
    ..._code,
    ..._archives,
    ..._images,
  };

  /// 请宿主拉起系统文件选择器，最多带回 [maxCount] 个文件。
  ///
  /// 通道不可用（单测 / 独立预览）或宿主抛错时返回 [QyraDocumentPick.empty]，
  /// **不向上抛**：调用方是 UI 手势，抛出去只会变成一个没人接的异步错误。
  Future<QyraDocumentPick> pick({required int maxCount}) async {
    if (maxCount <= 0) return QyraDocumentPick.empty;

    final Object? raw;
    try {
      raw = await _channel.invokeMethod<Object?>('pickFiles', <String, Object?>{'maxCount': maxCount});
    } on MissingPluginException {
      return QyraDocumentPick.empty;
    } on PlatformException catch (error, stack) {
      debugPrint('[qyra] pickFiles failed: ${error.code} ${error.message}\n$stack');
      return QyraDocumentPick.empty;
    }

    final payload = _asMap(raw);
    if (payload == null) return QyraDocumentPick.empty;

    switch (payload['status']) {
      case 'cancelled':
        return const QyraDocumentPick(
          accepted: <QyraAttachment>[],
          notices: <String>[],
          cancelled: true,
        );
      case 'busy':
        // 宿主上一次还没返回。文案交给页面层：它还要顺手把「仍在等待」状态和
        // 看门狗一起重置，光给一句话做不了那件事。
        return const QyraDocumentPick(
          accepted: <QyraAttachment>[],
          notices: <String>[],
          cancelled: false,
          busy: true,
        );
      case 'empty':
        // 「选择器回来了但一个 URI 都没有」既不是取消也不是失败，必须自己给一句：
        // 静默会让用户以为点空了或者界面卡住了。
        return const QyraDocumentPick(
          accepted: <QyraAttachment>[],
          notices: <String>['没有选中任何文件'],
          cancelled: false,
        );
      default:
        break;
    }

    return _filter(payload, maxCount: maxCount);
  }

  /// 把宿主给的原始 Map 解成一个附件。解析不了返回 null（宁缺勿错）。
  ///
  /// 公开给页面层复用：宿主推送的 `filesDropped` 里是同一套 file map。
  static QyraAttachment? attachmentFrom(Object? raw) {
    final map = _asMap(raw);
    if (map == null) return null;
    final path = map['path'];
    if (path is! String || path.isEmpty) return null;
    final rawName = map['name'];
    final name = (rawName is String && rawName.isNotEmpty) ? rawName : _baseName(path);
    final ext = _extensionOf(name);
    final mime = map['mime'];
    // 扩展名优先、MIME 兜底：宿主从 SAF 拿到的 MIME 有时是
    // application/octet-stream，而扩展名总是准的；反过来「无扩展名但 MIME 是
    // image/png」的情况也真实存在，两个信号取或最稳。
    final isImage = _images.contains(ext) || (mime is String && mime.startsWith('image/'));
    return QyraAttachment(path: path, name: name, isImage: isImage);
  }

  /// 三条闸门 + 文案合并。
  QyraDocumentPick _filter(Map<Object?, Object?> payload, {required int maxCount}) {
    final accepted = <QyraAttachment>[];
    // 单文件级别的拒绝，逐条攒着；攒够 3 条就合并成一句，否则 SnackBar 会连弹。
    final perFile = <String>[];
    var budgetDropped = 0;
    var usedBytes = 0;

    for (final entry in _asList(payload['files'])) {
      final item = attachmentFrom(entry);
      if (item == null) continue;

      final ext = _extensionOf(item.name);
      if (!_allowed.contains(ext)) {
        perFile.add(ext.isEmpty ? '不支持该文件' : '不支持 .$ext 文件');
        continue;
      }

      final size = _sizeOf(entry);
      if (size > perFileBytes) {
        perFile.add('${item.name} 超过 20 MB，已跳过');
        continue;
      }
      // 预算按「累计」算：单个都不大但一次拖进来十个，同样会把内存和后续解码拖垮。
      if (usedBytes + size > batchBytes) {
        budgetDropped++;
        continue;
      }
      // 宿主已经按 maxCount 截过一次，这里只是兜底：通道契约被破坏时不要把
      // 9 个上限撑破。
      if (accepted.length >= maxCount) break;

      usedBytes += size;
      accepted.add(item);
    }

    // 宿主自己先筛掉的（权限、读取失败、文件不存在）也计入「未能加入」。
    for (final raw in _asList(payload['skipped'])) {
      final map = _asMap(raw);
      final name = map?['name'];
      perFile.add((name is String && name.isNotEmpty) ? '$name 未能加入' : '该文件未能加入');
    }

    final notices = <String>[];
    if (perFile.length >= 3) {
      notices.add('${perFile.length} 个文件未能加入');
    } else {
      notices.addAll(perFile);
    }
    if (budgetDropped > 0) {
      // 预算拒绝单独成句：它是「批」级别的结论，和逐文件的拒绝不是一回事，
      // 合并进「N 个文件未能加入」会让用户不知道到底是哪个闸门拦的。
      notices.add('已跳过 $budgetDropped 个文件（本次最多 60 MB）');
    }

    return QyraDocumentPick(accepted: accepted, notices: notices, cancelled: false);
  }

  static String _extensionOf(String name) {
    final dot = name.lastIndexOf('.');
    if (dot < 0 || dot == name.length - 1) return '';
    return name.substring(dot + 1).toLowerCase();
  }

  static String _baseName(String path) {
    final parts = path.split(RegExp(r'[\\/]'));
    return parts.isEmpty ? path : parts.last;
  }

  static int _sizeOf(Object? raw) {
    final value = _asMap(raw)?['size'];
    if (value is int) return value;
    if (value is num) return value.toInt();
    return 0;
  }

  static Map<Object?, Object?>? _asMap(Object? raw) {
    if (raw is Map) return raw.cast<Object?, Object?>();
    return null;
  }

  static List<Object?> _asList(Object? raw) {
    if (raw is List) return raw;
    return const <Object?>[];
  }
}
