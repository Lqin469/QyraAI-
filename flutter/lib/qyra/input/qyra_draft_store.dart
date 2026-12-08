// 草稿存储 —— 让「写到一半切走了」不再丢字。
//
// 为什么用 SharedPreferences 而不是文件：草稿最多 8000 字符，量级上完全属于
// 「一个键值」；写文件要处理目录创建、并发写、部分写入，收益为零。
//
// 为什么要有 7 天过期：草稿是「刚才那段话」，不是笔记。一周前没发出去的半句话
// 下次冷启动时突然出现在输入框里，只会让人以为是串台。过期的处理是**连存储一起
// 清掉**，不留垃圾。

import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';

abstract final class QyraDraftStore {
  static const String _textKey = 'qyra_draft_text';
  static const String _savedAtKey = 'qyra_draft_saved_at';

  /// 单条草稿的字符上限。8000 字符约等于 40k 汉字字节，已经远超一次提问的长度，
  /// 再长就不是草稿而是粘贴事故了。
  static const int maxChars = 8000;

  /// 过期阈值。
  static const Duration ttl = Duration(days: 7);

  /// 读回上次的草稿。任何异常都退化成空串 —— 启动路径上的失败不该拦住 App。
  static Future<String> load() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final text = prefs.getString(_textKey) ?? '';
      if (text.isEmpty) return '';

      final savedAt = prefs.getInt(_savedAtKey) ?? 0;
      if (savedAt > 0) {
        final age = DateTime.now().difference(DateTime.fromMillisecondsSinceEpoch(savedAt));
        if (age > ttl) {
          await prefs.remove(_textKey);
          await prefs.remove(_savedAtKey);
          return '';
        }
      }
      return text;
    } catch (error, stack) {
      debugPrint('[qyra] draft load failed: $error\n$stack');
      return '';
    }
  }

  /// 写入草稿。
  ///
  /// `''` 也必须真的落盘：读侧只有「读到一个字符串」这一条路径，如果空串走
  /// 「删除键」，读侧就得处理 null 与「键不存在」两种额外情况，反而更容易出错。
  static Future<void> save(String text) async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final trimmed = text.length > maxChars ? text.substring(0, maxChars) : text;
      await prefs.setString(_textKey, trimmed);
      await prefs.setInt(_savedAtKey, DateTime.now().millisecondsSinceEpoch);
    } catch (error, stack) {
      // 草稿写失败是可接受的降级（大不了丢一次未发送的文字），但必须留痕，
      // 否则「草稿功能时灵时不灵」会变成一个查不动的玄学问题。
      debugPrint('[qyra] draft save failed: $error\n$stack');
    }
  }
}
