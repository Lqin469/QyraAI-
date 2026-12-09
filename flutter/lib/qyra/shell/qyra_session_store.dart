// 会话存储 —— 让「切走 / 杀进程 / 关覆盖页」之后还能把对话捞回来。
//
// 为什么也走 SharedPreferences：一屏对话最多几百条短消息，量级上仍是一个「键值」；
// 写文件要自己处理目录、并发与半截写入，而这份数据的价值只是「上次聊到哪」。
//
// 三条硬约定：
//   · **只存最少字段**：气泡 id、发送态、附件都活在内存里，重建时用不到；多存一份
//     只是多一处可能与 UI 脱节的副本；
//   · **加载路径绝不抛**：启动时读坏一次 JSON 就把整个对话页拦住，代价远大于丢一份
//     历史；`decode` 与 `load` 一律降级成空 bundle；
//   · **顺序语义只有一处**：调用方按 updatedAt 倒序排好再交进来，这里只负责截断，
//     不排序 —— 两处都排会让「谁排在前面」变成看谁先跑的一个隐式约定。

import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

/// 一条被持久化的消息。
///
/// 不存 id：气泡 id 只在单次会话内用来做 key，恢复时按顺序重新发号即可 ——
/// 存下来反而要处理「旧 id 与新 id 撞车」。
@immutable
class QyraStoredMessage {
  const QyraStoredMessage({required this.fromUser, required this.text, this.modeId});

  final bool fromUser;
  final String text;

  /// `'deepseek'` / `'aiqyll'`。可空：将来加第三种模式时，老数据不该被当成坏数据。
  final String? modeId;

  Map<String, Object?> toJson() => {
        'fromUser': fromUser,
        'text': text,
        if (modeId != null) 'modeId': modeId,
      };

  /// 宽容解析：结构不对就返回 null，由调用方丢弃这一条。
  static QyraStoredMessage? from(Object? raw) {
    if (raw is! Map) return null;
    final text = raw['text'];
    // 正文是唯一不能缺的字段：没有正文的消息恢复出来只是一个空气泡。
    if (text is! String) return null;
    final mode = raw['modeId'];
    return QyraStoredMessage(
      fromUser: raw['fromUser'] == true,
      text: text,
      modeId: mode is String && mode.isNotEmpty ? mode : null,
    );
  }
}

/// 一个会话。
@immutable
class QyraSessionEntry {
  const QyraSessionEntry({
    required this.id,
    required this.title,
    required this.updatedAt,
    required this.messages,
    this.modeId,
    this.pinned = false,
    this.customTitle,
  });

  final String id;

  /// 抽屉里显示的一行字，由 [QyraSessionStore.titleFor] 算出。
  ///
  /// 2.8 起它只是**自动标题**：用户重命名过之后，界面上显示的是 [displayTitle]。
  /// 两份分开存而不是直接覆盖 [title]，是为了让"改回自动标题"仍然可能 ——
  /// 只留一份的话，用户一旦重命名，原来那句首问就永久丢了。
  final String title;

  /// 最后一条消息的时间（ms since epoch），列表按它倒序。
  final int updatedAt;

  final List<QyraStoredMessage> messages;

  /// 这个会话的主模式，用于恢复后把模式段控拨回去。
  final String? modeId;

  /// 是否置顶（2.8）。置顶的排在最前、单独一组，且不受时间分组影响。
  final bool pinned;

  /// 用户手动起的名字（2.8）。null / 空白 = 没重命名过，用 [title]。
  final String? customTitle;

  /// 界面上该显示的名字：手动的优先，其次自动标题。
  String get displayTitle {
    final custom = customTitle?.trim();
    if (custom != null && custom.isNotEmpty) return custom;
    return title;
  }

  /// 正文摘要（2.8）：最后一条**用户消息**压成一行、截到 80 字。
  ///
  /// 用最后一条用户消息而不是最后一条消息：助手回复往往很长且以代码结尾，
  /// 拿它当摘要几乎必然是一行 ``` 或一句"以上就是"。
  /// 宿主靠它做"按内容搜索"，所以不落盘 —— 它是 messages 的派生物，
  /// 存一份只会多一处会过期的副本。
  String get excerpt {
    for (final message in messages.reversed) {
      if (!message.fromUser) continue;
      final normalized = message.text.replaceAll(RegExp(r'\s+'), ' ').trim();
      if (normalized.isEmpty) continue;
      final runes = normalized.runes.toList();
      return runes.length <= 80
          ? normalized
          : '${String.fromCharCodes(runes.take(80))}…';
    }
    return '';
  }

  QyraSessionEntry copyWith({
    String? title,
    int? updatedAt,
    List<QyraStoredMessage>? messages,
    String? modeId,
    bool? pinned,
    String? customTitle,
    /// 清除重命名、回到自动标题。需要一个显式开关：`customTitle: null`
    /// 在 copyWith 里与"不改这一项"无法区分。
    bool clearCustomTitle = false,
  }) =>
      QyraSessionEntry(
        id: id,
        title: title ?? this.title,
        updatedAt: updatedAt ?? this.updatedAt,
        messages: messages ?? this.messages,
        modeId: modeId ?? this.modeId,
        pinned: pinned ?? this.pinned,
        customTitle: clearCustomTitle ? null : (customTitle ?? this.customTitle),
      );

  Map<String, Object?> toJson() => {
        'id': id,
        'title': title,
        'updatedAt': updatedAt,
        if (modeId != null) 'modeId': modeId,
        if (pinned) 'pinned': true,
        if (customTitle != null && customTitle!.isNotEmpty) 'customTitle': customTitle,
        'messages': [for (final m in messages) m.toJson()],
      };
}

/// 整份会话清单 + 当前活动会话。
@immutable
class QyraSessionBundle {
  const QyraSessionBundle({required this.items, required this.activeId});

  const QyraSessionBundle.empty()
      : items = const <QyraSessionEntry>[],
        activeId = '';

  final List<QyraSessionEntry> items;
  final String activeId;
}

abstract final class QyraSessionStore {
  static const String key = 'qyra_sessions_v1';

  /// 最多留 30 个会话：再多，抽屉里也翻不完，而每条都占一份 JSON。
  static const int maxSessions = 30;

  /// 每个会话最多 200 条消息。超出就从**最早的**开始丢 —— 保留最近上下文
  /// 对「接着聊」更有用，而更早的那部分本来也已经滑出模型的上下文窗口。
  static const int maxMessagesPerSession = 200;

  /// 标题取首条用户消息。超过 20 个 rune 截断补省略号。
  ///
  /// 用 `runes` 而不是 `String.length`：中文与 emoji 在 UTF-16 里各占 1 / 2 个
  /// code unit，按 length 截会把一个 emoji 劈成两半，显示成一个方块。
  static String titleFor(List<QyraStoredMessage> messages) {
    for (final message in messages) {
      if (!message.fromUser) continue;
      // 连续空白压成一个空格：用户经常在提问里换行，直接拿来当标题会让抽屉
      // 那一行出现一条「半截 + 省略号」的空洞。
      final normalized = message.text.replaceAll(RegExp(r'\s+'), ' ').trim();
      if (normalized.isEmpty) continue;
      final runes = normalized.runes.toList();
      if (runes.length > 20) {
        return '${String.fromCharCodes(runes.take(20))}…';
      }
      return normalized;
    }
    return '新对话';
  }

  static String encode(QyraSessionBundle bundle) {
    final items = bundle.items.take(maxSessions).map((entry) {
      final messages = entry.messages.length > maxMessagesPerSession
          ? entry.messages.sublist(entry.messages.length - maxMessagesPerSession)
          : entry.messages;
      return entry.copyWith(messages: messages).toJson();
    }).toList();
    return jsonEncode({'activeId': bundle.activeId, 'items': items});
  }

  /// 宽容解析：任何结构问题都降级，不抛。
  static QyraSessionBundle decode(String? raw) {
    if (raw == null || raw.isEmpty) return const QyraSessionBundle.empty();
    final Object? parsed;
    try {
      parsed = jsonDecode(raw);
    } catch (error) {
      // 坏 JSON（半截写入 / 手改过 / 版本迁移失败）只丢历史，不拦启动。
      debugPrint('[qyra] session decode failed: $error');
      return const QyraSessionBundle.empty();
    }
    if (parsed is! Map) return const QyraSessionBundle.empty();

    final items = <QyraSessionEntry>[];
    final rawItems = parsed['items'];
    if (rawItems is List) {
      for (final item in rawItems) {
        if (item is! Map) continue;
        final id = item['id'];
        // 没有 id 的条目无法被 openSession / deleteSession 指到，留着只是垃圾。
        if (id is! String || id.isEmpty) continue;
        final messages = <QyraStoredMessage>[];
        final rawMessages = item['messages'];
        if (rawMessages is List) {
          for (final rawMessage in rawMessages) {
            final message = QyraStoredMessage.from(rawMessage);
            if (message != null) messages.add(message);
          }
        }
        final title = item['title'];
        final updatedAt = item['updatedAt'];
        final mode = item['modeId'];
        final custom = item['customTitle'];
        items.add(
          QyraSessionEntry(
            id: id,
            title: title is String && title.isNotEmpty ? title : titleFor(messages),
            updatedAt: updatedAt is int
                ? updatedAt
                : (updatedAt is num ? updatedAt.toInt() : 0),
            messages: messages,
            modeId: mode is String && mode.isNotEmpty ? mode : null,
            // 老数据里没有这两项：缺字段一律当"没置顶 / 没重命名过"，
            // 不能因为升级就把历史会话读丢（这正是宽容解析存在的意义）。
            pinned: item['pinned'] == true,
            customTitle: custom is String && custom.trim().isNotEmpty ? custom : null,
          ),
        );
      }
    }
    if (items.isEmpty) return const QyraSessionBundle.empty();

    final rawActive = parsed['activeId'];
    final activeId = rawActive is String && items.any((entry) => entry.id == rawActive)
        ? rawActive
        : items.first.id;
    return QyraSessionBundle(items: items, activeId: activeId);
  }

  static Future<QyraSessionBundle> load() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      return decode(prefs.getString(key));
    } catch (error, stack) {
      debugPrint('[qyra] session load failed: $error\n$stack');
      return const QyraSessionBundle.empty();
    }
  }

  /// 落盘。失败静默：存不下历史不该让对话页崩掉，顶多下次恢复时少一段。
  static Future<void> save(QyraSessionBundle bundle) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString(key, encode(bundle));
    } catch (error, stack) {
      debugPrint('[qyra] session save failed: $error\n$stack');
    }
  }
}
